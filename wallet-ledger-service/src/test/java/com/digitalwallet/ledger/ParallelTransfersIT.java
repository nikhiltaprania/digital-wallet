package com.digitalwallet.ledger;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.AccountType;
import com.digitalwallet.ledger.domain.TransactionType;
import com.digitalwallet.ledger.service.LedgerService;
import com.digitalwallet.ledger.service.PostTransactionCommand;
import com.digitalwallet.ledger.support.AbstractPostgresIT;
import com.digitalwallet.ledger.support.TestSecurity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariant I3 (docs/03-ledger-design.md §4): no lost updates / no double-spend
 * under concurrency.
 *
 * <p>Funds a source with exactly enough for 40 transfers, then fires 50 of them in
 * parallel (each a distinct Idempotency-Key) against that one account. Deterministic
 * outcome under deterministic-ordered pessimistic locking: exactly 40 succeed, 10 are
 * rejected for insufficient funds, the source lands at exactly 0 (never negative),
 * and debits equal credits — i.e. no money was spent twice and no update was lost.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestSecurity.class)
class ParallelTransfersIT extends AbstractPostgresIT {

    private static final int PARALLELISM = 50;
    private static final long AMOUNT = 1_000L;
    private static final int AFFORDABLE = 40;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private LedgerService ledger;

    @Test
    void fiftyParallelTransfersOnOneAccountNeverLoseOrDoubleSpend() throws Exception {
        UUID owner = UUID.randomUUID();
        Account system = ledger.createAccount(UUID.randomUUID(), AccountType.SYSTEM, "USD");
        Account source = ledger.createAccount(owner, AccountType.USER, "USD");
        Account dest = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "USD");
        ledger.postTransaction(new PostTransactionCommand(
                system.getId(), source.getId(), AMOUNT * AFFORDABLE, "USD", TransactionType.DEPOSIT, "seed"));

        AtomicInteger created = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        AtomicInteger other = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(PARALLELISM);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < PARALLELISM; i++) {
            futures.add(pool.submit(() -> {
                ResponseEntity<String> response = postTransfer(
                        UUID.randomUUID().toString(), owner, source.getId(), dest.getId(), AMOUNT);
                if (response.getStatusCode() == HttpStatus.CREATED) {
                    created.incrementAndGet();
                } else if (response.getStatusCode() == HttpStatus.UNPROCESSABLE_ENTITY) {
                    rejected.incrementAndGet();
                } else {
                    other.incrementAndGet();
                }
            }));
        }
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();

        // Exactly the affordable number succeeded; the rest were cleanly rejected.
        assertThat(other.get()).isZero();
        assertThat(created.get()).isEqualTo(AFFORDABLE);
        assertThat(rejected.get()).isEqualTo(PARALLELISM - AFFORDABLE);

        // No lost update, no double-spend, no overdraft.
        assertThat(ledger.getAccount(source.getId()).getBalance()).isZero();
        assertThat(ledger.getAccount(dest.getId()).getBalance()).isEqualTo(AMOUNT * AFFORDABLE);
    }

    private ResponseEntity<String> postTransfer(String key, UUID owner, UUID source, UUID dest, long amount) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        headers.set("X-Txn-Authorization", TestSecurity.stepUpToken(owner));
        headers.setBearerAuth(TestSecurity.userToken(owner));
        String body = """
                {"sourceAccountId":"%s","destinationAccountId":"%s","amount":%d,"currency":"USD","reference":"p"}"""
                .formatted(source, dest, amount);
        return rest.exchange("/api/v1/transfers", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }
}
