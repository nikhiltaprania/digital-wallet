package com.digitalwallet.ledger;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.AccountType;
import com.digitalwallet.ledger.domain.TransactionType;
import com.digitalwallet.ledger.exception.ConcurrencyConflictException;
import com.digitalwallet.ledger.exception.InsufficientFundsException;
import com.digitalwallet.ledger.service.LedgerService;
import com.digitalwallet.ledger.service.PostTransactionCommand;
import com.digitalwallet.ledger.support.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariant I1 (docs/03-ledger-design.md §4): the ledger ALWAYS balances.
 *
 * <p>Drives many randomized, concurrent transfers across real Postgres and then
 * asserts the four storage-level truths of a double-entry ledger:
 * <ol>
 *   <li>the sum of ALL account balances is exactly zero;</li>
 *   <li>every account's materialized balance equals the signed sum of its entries;</li>
 *   <li>every transaction's entries sum to zero (and there are exactly two);</li>
 *   <li>no USER wallet is ever negative.</li>
 * </ol>
 * The randomized over-spend attempts also exercise atomic rollback: a rejected
 * transfer must leave no trace.
 */
@SpringBootTest
class LedgerInvariantIT extends AbstractPostgresIT {

    private static final int USER_ACCOUNTS = 12;
    private static final long INITIAL_FUNDING = 1_000_000L;   // minor units per user
    private static final int TRANSFERS = 400;
    private static final int THREADS = 16;

    @Autowired
    private LedgerService ledger;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void ledgerAlwaysBalancesUnderManyConcurrentTransfers() throws Exception {
        // External funding source: a SYSTEM account that may go negative.
        Account system = ledger.createAccount(UUID.randomUUID(), AccountType.SYSTEM, "USD");

        List<UUID> users = new ArrayList<>();
        for (int i = 0; i < USER_ACCOUNTS; i++) {
            Account user = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "USD");
            users.add(user.getId());
            // Fund the wallet (DEPOSIT: SYSTEM -> USER). System goes negative; total stays 0.
            ledger.postTransaction(new PostTransactionCommand(
                    system.getId(), user.getId(), INITIAL_FUNDING, "USD", TransactionType.DEPOSIT, "seed"));
        }

        long fundedTotalAcrossUsers = (long) USER_ACCOUNTS * INITIAL_FUNDING;

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < TRANSFERS; i++) {
            futures.add(pool.submit(() -> {
                UUID from = users.get(ThreadLocalRandom.current().nextInt(users.size()));
                UUID to;
                do {
                    to = users.get(ThreadLocalRandom.current().nextInt(users.size()));
                } while (to.equals(from));
                long amount = ThreadLocalRandom.current().nextLong(1L, 5_000L);
                try {
                    ledger.postTransaction(new PostTransactionCommand(
                            from, to, amount, "USD", TransactionType.TRANSFER, "rand"));
                } catch (InsufficientFundsException | ConcurrencyConflictException expected) {
                    // Both are acceptable outcomes; neither may corrupt the ledger.
                }
            }));
        }
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();

        // (1) Total across ALL accounts is exactly zero.
        Long totalBalance = jdbc.queryForObject("SELECT COALESCE(SUM(balance), 0) FROM account", Long.class);
        assertThat(totalBalance).isZero();

        // (2) Each account's balance equals the signed sum of its entries.
        List<Map<String, Object>> perAccount = jdbc.queryForList(
                "SELECT a.id::text AS id, a.balance AS balance, "
                        + "COALESCE(SUM(CASE e.direction WHEN 'CREDIT' THEN e.amount ELSE -e.amount END), 0) AS derived "
                        + "FROM account a LEFT JOIN ledger_entry e ON e.account_id = a.id "
                        + "GROUP BY a.id, a.balance");
        assertThat(perAccount).isNotEmpty();
        for (Map<String, Object> row : perAccount) {
            long balance = ((Number) row.get("balance")).longValue();
            long derived = ((Number) row.get("derived")).longValue();
            assertThat(balance)
                    .as("account %s balance must equal sum of its entries", row.get("id"))
                    .isEqualTo(derived);
        }

        // (3) Every transaction's entries sum to zero, with exactly two entries.
        List<Map<String, Object>> perTxn = jdbc.queryForList(
                "SELECT transaction_id::text AS tid, "
                        + "SUM(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END) AS net, "
                        + "COUNT(*) AS cnt FROM ledger_entry GROUP BY transaction_id");
        assertThat(perTxn).isNotEmpty();
        for (Map<String, Object> row : perTxn) {
            assertThat(((Number) row.get("net")).longValue())
                    .as("transaction %s entries must sum to zero", row.get("tid"))
                    .isZero();
            assertThat(((Number) row.get("cnt")).longValue())
                    .as("transaction %s must have exactly two entries", row.get("tid"))
                    .isEqualTo(2);
        }

        // (4) No USER wallet is negative; this test's system account holds exactly the
        //     negative of what it funded. Scoped by id because the Postgres container is
        //     shared across test classes — the GLOBAL invariants above hold regardless of
        //     other tests' data, but this funding figure is specific to this test.
        Integer negativeUsers = jdbc.queryForObject(
                "SELECT COUNT(*) FROM account WHERE type = 'USER' AND balance < 0", Integer.class);
        assertThat(negativeUsers).isZero();

        Long systemBalance = jdbc.queryForObject(
                "SELECT balance FROM account WHERE id = ?", Long.class, system.getId());
        assertThat(systemBalance).isEqualTo(-fundedTotalAcrossUsers);
    }
}
