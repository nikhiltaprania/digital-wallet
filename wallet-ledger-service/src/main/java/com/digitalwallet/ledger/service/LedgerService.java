package com.digitalwallet.ledger.service;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.AccountStatus;
import com.digitalwallet.ledger.domain.AccountType;
import com.digitalwallet.ledger.domain.Direction;
import com.digitalwallet.ledger.domain.LedgerEntry;
import com.digitalwallet.ledger.domain.LedgerTransaction;
import com.digitalwallet.ledger.domain.Vpa;
import com.digitalwallet.ledger.exception.AccountNotFoundException;
import com.digitalwallet.ledger.exception.ConcurrencyConflictException;
import com.digitalwallet.ledger.exception.CurrencyMismatchException;
import com.digitalwallet.ledger.exception.InactiveAccountException;
import com.digitalwallet.ledger.exception.InsufficientFundsException;
import com.digitalwallet.ledger.exception.NotAccountOwnerException;
import com.digitalwallet.ledger.exception.RecipientNotFoundException;
import com.digitalwallet.ledger.repository.AccountRepository;
import com.digitalwallet.ledger.repository.LedgerEntryRepository;
import com.digitalwallet.ledger.repository.LedgerTransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * The only component permitted to write ledger rows. Posts balanced double-entry
 * transactions atomically and maintains the materialized balances, with bounded
 * optimistic-lock retry (ADR-0007). Every invariant in docs/03-ledger-design.md
 * is upheld here and backstopped by DB constraints.
 */
@Service
public class LedgerService {

    private static final Logger log = LoggerFactory.getLogger(LedgerService.class);
    private static final int MAX_ATTEMPTS = 5;

    private final AccountRepository accounts;
    private final LedgerTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final TransactionTemplate txTemplate;

    public LedgerService(AccountRepository accounts,
                         LedgerTransactionRepository transactions,
                         LedgerEntryRepository entries,
                         PlatformTransactionManager txManager) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.entries = entries;
        // Each posting attempt runs in its own transaction so a retry re-reads
        // fresh balances/versions after an optimistic-lock conflict.
        this.txTemplate = new TransactionTemplate(txManager);
    }

    @Transactional
    public Account createAccount(UUID ownerId, String ownerName, AccountType type, String currency) {
        Account account = Account.open(ownerId, ownerName, type, normalizeCurrency(currency));
        return accounts.save(account);
    }

    /** Convenience overload without a denormalized owner name (used by tests / internal callers). */
    @Transactional
    public Account createAccount(UUID ownerId, AccountType type, String currency) {
        return createAccount(ownerId, null, type, currency);
    }

    @Transactional(readOnly = true)
    public Account getAccount(UUID accountId) {
        return accounts.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    @Transactional(readOnly = true)
    public List<Account> listAccounts(UUID ownerId) {
        return accounts.findByOwnerIdOrderByCreatedAtAsc(ownerId);
    }

    /**
     * Resolves a recipient handle to a destination wallet. Accepts, in priority order (P2, docs/18):
     * a VPA ({@code alice@wallet}, the preferred handle), an all-digits wallet number, or a bare
     * username. A VPA is reduced to its local part and resolved as a username; a <em>merchant</em>
     * VPA ({@code merchant.x@wallet}) is rejected — you pay a merchant, you don't transfer to one.
     * Throws {@link RecipientNotFoundException} if nothing matches.
     */
    @Transactional(readOnly = true)
    public Account resolveRecipient(String handle, String currency) {
        String h = handle.trim();
        if (Vpa.isVpa(h)) {
            String local = Vpa.localPart(h);
            if (Vpa.isMerchantLocalPart(local)) {
                // A merchant address is not a person-to-person recipient.
                throw new RecipientNotFoundException(handle);
            }
            h = local; // resolve the local part as a username
        }
        Optional<Account> found = h.matches("\\d{6,}")
                ? accounts.findByWalletNumber(h)
                : accounts.findFirstByOwnerNameIgnoreCaseAndCurrencyAndStatusOrderByCreatedAtAsc(
                        h, normalizeCurrency(currency), AccountStatus.ACTIVE);
        return found.orElseThrow(() -> new RecipientNotFoundException(handle));
    }

    // ---------------------------------------------------------------- lifecycle (R3)
    // Each transition locks the account row (SELECT … FOR UPDATE) so it serializes with any
    // in-flight transfer — e.g. a close can't observe a zero balance that a concurrent
    // deposit is about to change. Wallets are never deleted (docs/16 §A4).

    @Transactional
    public Account freezeAccount(UUID accountId) {
        Account account = lockAccount(accountId);
        account.freeze();
        return accounts.save(account);
    }

    @Transactional
    public Account unfreezeAccount(UUID accountId) {
        Account account = lockAccount(accountId);
        account.unfreeze();
        return accounts.save(account);
    }

    @Transactional
    public Account closeAccount(UUID accountId) {
        Account account = lockAccount(accountId);
        account.close();
        return accounts.save(account);
    }

    private Account lockAccount(UUID accountId) {
        return accounts.findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    @Transactional(readOnly = true)
    public Page<LedgerEntry> getStatement(UUID accountId, Pageable pageable) {
        if (!accounts.existsById(accountId)) {
            throw new AccountNotFoundException(accountId);
        }
        return entries.findByAccountIdOrderByCreatedAtDescIdDesc(accountId, pageable);
    }

    /** Loads the transactions for a set of ids (one query) so a statement page can be
     *  enriched with type + reference without an N+1 lookup (R5). */
    @Transactional(readOnly = true)
    public Map<UUID, LedgerTransaction> getTransactions(Collection<UUID> ids) {
        return transactions.findAllById(ids).stream()
                .collect(Collectors.toMap(LedgerTransaction::getId, t -> t));
    }

    /** All entries (both sides) of a set of transactions — to resolve counterparties (B3). */
    @Transactional(readOnly = true)
    public List<LedgerEntry> getEntriesByTransactionIds(Collection<UUID> txnIds) {
        return entries.findByTransactionIdIn(txnIds);
    }

    /** Loads accounts by id (one query) for counterparty name/number lookups (B3). */
    @Transactional(readOnly = true)
    public Map<UUID, Account> getAccountsByIds(Collection<UUID> ids) {
        return accounts.findAllById(ids).stream()
                .collect(Collectors.toMap(Account::getId, a -> a));
    }

    /**
     * Posts a balanced transaction (DEBIT source, CREDIT destination) in a single
     * local transaction, retrying on optimistic-lock conflict up to a bounded
     * number of attempts. Either the whole movement commits or nothing does.
     */
    public LedgerTransaction postTransaction(PostTransactionCommand cmd) {
        int attempt = 0;
        while (true) {
            attempt++;
            try {
                return txTemplate.execute(status -> applyTransfer(cmd, null));
            } catch (ObjectOptimisticLockingFailureException | CannotAcquireLockException conflict) {
                // Deterministic ordered pessimistic locking (doPost) makes deadlock
                // structurally impossible on the transfer path; this bounded retry is
                // a defensive backstop for any residual lock contention/timeout.
                if (attempt >= MAX_ATTEMPTS) {
                    throw new ConcurrencyConflictException(
                            "Could not post transaction after " + MAX_ATTEMPTS + " attempts due to contention");
                }
                backoff(attempt);
            }
        }
    }

    /**
     * Applies one balanced transfer (DEBIT source, CREDIT destination) — locking,
     * validation, entry writes, and balance updates. <b>Must be called within an
     * existing transaction</b> (e.g. {@link #postTransaction} or the idempotent
     * transfer flow), so the caller can compose it with idempotency/outbox writes in
     * the same atomic unit. {@code MANDATORY} enforces that for external callers.
     *
     * @param expectedSourceOwner if non-null, the source account must be owned by this
     *                            subject (checked on the LOCKED row); otherwise 403.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LedgerTransaction applyTransfer(PostTransactionCommand cmd, UUID expectedSourceOwner) {
        // Deterministic lock ordering (ADR-0007): always acquire the lower account
        // id first, so two opposing transfers (A->B and B->A) take their row locks
        // in the same global order and serialize instead of deadlocking.
        //
        // These locked reads are the ONLY load of each account — no unlocked pre-read
        // first, which would seed the persistence context with a stale @Version and
        // cause spurious optimistic-lock failures under contention.
        UUID firstId;
        UUID secondId;
        if (cmd.sourceAccountId().compareTo(cmd.destinationAccountId()) < 0) {
            firstId = cmd.sourceAccountId();
            secondId = cmd.destinationAccountId();
        } else {
            firstId = cmd.destinationAccountId();
            secondId = cmd.sourceAccountId();
        }
        Account first = accounts.findByIdForUpdate(firstId)
                .orElseThrow(() -> new AccountNotFoundException(firstId));
        Account second = accounts.findByIdForUpdate(secondId)
                .orElseThrow(() -> new AccountNotFoundException(secondId));

        Account source = cmd.sourceAccountId().equals(first.getId()) ? first : second;
        Account destination = (source == first) ? second : first;

        if (expectedSourceOwner != null && !source.getOwnerId().equals(expectedSourceOwner)) {
            throw new NotAccountOwnerException(source.getId());
        }

        String currency = normalizeCurrency(cmd.currency());
        if (!source.getCurrency().equals(currency) || !destination.getCurrency().equals(currency)) {
            throw new CurrencyMismatchException("Currency mismatch: tx=" + currency
                    + ", source=" + source.getCurrency() + ", destination=" + destination.getCurrency());
        }
        if (!source.isActive()) {
            throw new InactiveAccountException(source.getId());
        }
        if (!destination.isActive()) {
            throw new InactiveAccountException(destination.getId());
        }
        if (source.getType() == AccountType.USER && source.getBalance() < cmd.amount()) {
            throw new InsufficientFundsException(source.getId(), source.getBalance(), cmd.amount());
        }

        LedgerTransaction txn = transactions.save(
                LedgerTransaction.completed(cmd.type(), cmd.reference()));

        entries.save(LedgerEntry.of(txn.getId(), source.getId(), Direction.DEBIT, cmd.amount(), currency));
        entries.save(LedgerEntry.of(txn.getId(), destination.getId(), Direction.CREDIT, cmd.amount(), currency));

        source.debit(cmd.amount());
        destination.credit(cmd.amount());
        // Dirty-checked entities are flushed at commit; @Version guards against
        // lost updates (a concurrent change to either account fails the commit).
        return txn;
    }

    private static void backoff(int attempt) {
        try {
            long jitterMillis = ThreadLocalRandom.current().nextLong(5L, 15L) * attempt;
            Thread.sleep(jitterMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConcurrencyConflictException("Interrupted during retry backoff");
        }
    }

    private static String normalizeCurrency(String currency) {
        return currency == null ? null : currency.trim().toUpperCase();
    }
}
