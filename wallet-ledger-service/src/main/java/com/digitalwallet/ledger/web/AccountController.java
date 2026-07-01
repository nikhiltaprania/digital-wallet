package com.digitalwallet.ledger.web;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.AccountType;
import com.digitalwallet.ledger.domain.LedgerEntry;
import com.digitalwallet.ledger.domain.TransactionType;
import com.digitalwallet.ledger.event.AccountEventPublisher;
import com.digitalwallet.ledger.exception.NotAccountOwnerException;
import com.digitalwallet.ledger.security.AuthSupport;
import com.digitalwallet.ledger.security.StepUpAuthorization;
import com.digitalwallet.ledger.service.LedgerService;
import com.digitalwallet.ledger.service.TransferCommand;
import com.digitalwallet.ledger.service.TransferResult;
import com.digitalwallet.ledger.service.TransferService;
import com.digitalwallet.ledger.web.dto.AccountResponse;
import com.digitalwallet.ledger.web.dto.CreateAccountRequest;
import com.digitalwallet.ledger.web.dto.DepositRequest;
import com.digitalwallet.ledger.web.dto.EntryResponse;
import com.digitalwallet.ledger.web.dto.PageResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Account/wallet endpoints (docs/04-api-contracts.md): creation, balance, listing,
 * deposits, lifecycle (freeze/unfreeze/close), and the paged statement.
 *
 * <p>The owner is always the authenticated subject, taken from the JWT {@code sub}
 * claim — never from the request body or a client-supplied header (docs/08 §2).
 * Reads and mutations are ownership-checked; an admin may act on any wallet.
 */
@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private static final int MAX_PAGE_SIZE = 200;
    /** External-funding SYSTEM account seeded by V5; source of wallet top-ups. */
    static final UUID FUNDING_ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private final LedgerService ledger;
    private final TransferService transferService;
    private final AccountEventPublisher accountEvents;
    private final StepUpAuthorization stepUp;

    public AccountController(LedgerService ledger, TransferService transferService,
                            AccountEventPublisher accountEvents,
                            StepUpAuthorization stepUp) {
        this.ledger = ledger;
        this.transferService = transferService;
        this.accountEvents = accountEvents;
        this.stepUp = stepUp;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> createAccount(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateAccountRequest request,
            UriComponentsBuilder uriBuilder) {

        // Owner is the authenticated subject — never taken from the request (docs/08 §2).
        // The owner's handle (name claim) is denormalized for display (docs/17, B1).
        Account account = ledger.createAccount(AuthSupport.subject(jwt), AuthSupport.name(jwt),
                AccountType.USER, request.currency());
        accountEvents.accountCreated(account);
        URI location = uriBuilder.path("/api/v1/accounts/{id}")
                .buildAndExpand(account.getId()).toUri();
        return ResponseEntity.created(location).body(AccountResponse.from(account));
    }

    /** The caller's own wallets — the customer Home list (docs/15 §11.4). */
    @GetMapping
    public List<AccountResponse> listAccounts(@AuthenticationPrincipal Jwt jwt) {
        return ledger.listAccounts(AuthSupport.subject(jwt)).stream()
                .map(AccountResponse::from)
                .toList();
    }

    @GetMapping("/{accountId}")
    public AccountResponse getAccount(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId) {
        Account account = ledger.getAccount(accountId);
        requireOwnerOrAdmin(jwt, account);
        return AccountResponse.from(account);
    }

    /**
     * Top up a wallet from the external-funding account (idempotent on Idempotency-Key).
     * The minimal funding primitive for the MVP; in production this inbound flow would
     * itself be a PSP-backed saga and sit behind auth.
     */
    @PostMapping("/{accountId}/deposits")
    public ResponseEntity<String> deposit(@AuthenticationPrincipal Jwt jwt,
                                          @PathVariable UUID accountId,
                                          @RequestHeader("Idempotency-Key") String idempotencyKey,
                                          @Valid @RequestBody DepositRequest request) {
        requireOwnerOrAdmin(jwt, ledger.getAccount(accountId));
        TransferCommand command = new TransferCommand(
                FUNDING_ACCOUNT_ID, accountId, request.amount(), request.currency(), request.reference());
        // Deposit is funded by the system account; ownership of the TARGET wallet was
        // already checked above, so no source-owner check here.
        TransferResult result = transferService.internalTransfer(
                idempotencyKey, command, TransactionType.DEPOSIT, null);
        return ResponseEntity.status(result.status())
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Idempotency-Replayed", Boolean.toString(result.replayed()))
                .body(result.body());
    }

    /** Reversible hold on the wallet (owner or admin). Blocks money in/out until unfrozen. */
    @PostMapping("/{accountId}/freeze")
    public AccountResponse freeze(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId) {
        requireOwnerOrAdmin(jwt, ledger.getAccount(accountId));
        return AccountResponse.from(ledger.freezeAccount(accountId));
    }

    @PostMapping("/{accountId}/unfreeze")
    public AccountResponse unfreeze(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId) {
        requireOwnerOrAdmin(jwt, ledger.getAccount(accountId));
        return AccountResponse.from(ledger.unfreezeAccount(accountId));
    }

    /** Permanently close the wallet (owner or admin). Requires a zero balance; never reopened. */
    @PostMapping("/{accountId}/close")
    public AccountResponse close(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId,
                                @RequestHeader(value = "X-Txn-Authorization", required = false) String stepUpToken) {
        // Closing a wallet is a high-risk, irreversible action — require PIN step-up (P1, docs/18).
        stepUp.require(stepUpToken, jwt.getSubject());
        requireOwnerOrAdmin(jwt, ledger.getAccount(accountId));
        return AccountResponse.from(ledger.closeAccount(accountId));
    }

    @GetMapping("/{accountId}/statement")
    public PageResponse<EntryResponse> getStatement(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID accountId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        requireOwnerOrAdmin(jwt, ledger.getAccount(accountId));
        int boundedSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Page<LedgerEntry> entries = ledger.getStatement(accountId, PageRequest.of(Math.max(page, 0), boundedSize));
        // Enrich each line with its transaction (type + reference) and counterparty (name +
        // wallet number) — all via batch lookups, no N+1.
        Set<UUID> txnIds = entries.getContent().stream().map(LedgerEntry::getTransactionId)
                .collect(Collectors.toSet());
        var txns = ledger.getTransactions(txnIds);
        // For each transaction, the counterparty is the entry on the OTHER account.
        Map<UUID, UUID> counterpartyByTxn = new HashMap<>();
        for (var en : ledger.getEntriesByTransactionIds(txnIds)) {
            if (!en.getAccountId().equals(accountId)) {
                counterpartyByTxn.put(en.getTransactionId(), en.getAccountId());
            }
        }
        var counterpartyAccounts = ledger.getAccountsByIds(new HashSet<>(counterpartyByTxn.values()));
        return PageResponse.of(entries, e -> EntryResponse.from(
                e,
                txns.get(e.getTransactionId()),
                counterpartyAccounts.get(counterpartyByTxn.get(e.getTransactionId()))));
    }

    private static void requireOwnerOrAdmin(Jwt jwt, Account account) {
        if (!AuthSupport.isAdmin(jwt) && !account.getOwnerId().equals(AuthSupport.subject(jwt))) {
            throw new NotAccountOwnerException(account.getId());
        }
    }
}
