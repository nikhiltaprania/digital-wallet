package com.digitalwallet.ledger;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.AccountType;
import com.digitalwallet.ledger.domain.TransactionType;
import com.digitalwallet.ledger.service.LedgerService;
import com.digitalwallet.ledger.service.PostTransactionCommand;
import com.digitalwallet.ledger.support.AbstractPostgresIT;
import com.digitalwallet.ledger.support.TestSecurity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariant I2 (docs/03-ledger-design.md §4): idempotency on every mutation. A
 * repeated Idempotency-Key — fired sequentially OR concurrently — returns the
 * original result and moves money exactly once.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestSecurity.class)
class DuplicateKeyTransferIT extends AbstractPostgresIT {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private LedgerService ledger;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void sameKeyTwiceMovesMoneyOnce_sequential() throws Exception {
        UUID owner = UUID.randomUUID();
        Account source = fundedSource(owner, 100_000L);
        Account dest = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "USD");
        String key = UUID.randomUUID().toString();

        ResponseEntity<String> first = postTransfer(key, owner, source.getId(), dest.getId(), 10_000L);
        ResponseEntity<String> second = postTransfer(key, owner, source.getId(), dest.getId(), 10_000L);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // The second response is a verbatim replay of the first.
        assertThat(txnId(second)).isEqualTo(txnId(first));
        assertThat(first.getHeaders().getFirst("X-Idempotency-Replayed")).isEqualTo("false");
        assertThat(second.getHeaders().getFirst("X-Idempotency-Replayed")).isEqualTo("true");

        // Money moved exactly once.
        assertThat(ledger.getAccount(source.getId()).getBalance()).isEqualTo(90_000L);
        assertThat(ledger.getAccount(dest.getId()).getBalance()).isEqualTo(10_000L);
    }

    @Test
    void sameKeyConcurrentlyMovesMoneyOnce() throws Exception {
        UUID owner = UUID.randomUUID();
        Account source = fundedSource(owner, 100_000L);
        Account dest = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "USD");
        String key = UUID.randomUUID().toString();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<ResponseEntity<String>> call =
                () -> postTransfer(key, owner, source.getId(), dest.getId(), 25_000L);
        Future<ResponseEntity<String>> a = pool.submit(call);
        Future<ResponseEntity<String>> b = pool.submit(call);
        ResponseEntity<String> r1 = a.get();
        ResponseEntity<String> r2 = b.get();
        pool.shutdown();

        // Both succeed and return the SAME transaction id (one fresh, one replay).
        assertThat(r1.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(r2.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(txnId(r1)).isEqualTo(txnId(r2));

        // Money moved exactly once despite two concurrent requests.
        assertThat(ledger.getAccount(source.getId()).getBalance()).isEqualTo(75_000L);
        assertThat(ledger.getAccount(dest.getId()).getBalance()).isEqualTo(25_000L);
    }

    @Test
    void sameKeyDifferentBodyIsConflict() {
        UUID owner = UUID.randomUUID();
        Account source = fundedSource(owner, 100_000L);
        Account dest = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "USD");
        String key = UUID.randomUUID().toString();

        ResponseEntity<String> first = postTransfer(key, owner, source.getId(), dest.getId(), 10_000L);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // Same key, different amount -> 409 Conflict; original effect stands.
        ResponseEntity<String> conflict = postTransfer(key, owner, source.getId(), dest.getId(), 20_000L);
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ledger.getAccount(source.getId()).getBalance()).isEqualTo(90_000L);
    }

    private Account fundedSource(UUID owner, long amount) {
        Account system = ledger.createAccount(UUID.randomUUID(), AccountType.SYSTEM, "USD");
        Account source = ledger.createAccount(owner, AccountType.USER, "USD");
        ledger.postTransaction(new PostTransactionCommand(
                system.getId(), source.getId(), amount, "USD", TransactionType.DEPOSIT, "seed"));
        return source;
    }

    private ResponseEntity<String> postTransfer(String key, UUID owner, UUID source, UUID dest, long amount) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        headers.set("X-Txn-Authorization", TestSecurity.stepUpToken(owner));
        headers.setBearerAuth(TestSecurity.userToken(owner));
        String body = """
                {"sourceAccountId":"%s","destinationAccountId":"%s","amount":%d,"currency":"USD","reference":"t"}"""
                .formatted(source, dest, amount);
        return rest.exchange("/api/v1/transfers", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }

    private String txnId(ResponseEntity<String> response) throws Exception {
        JsonNode node = objectMapper.readTree(response.getBody());
        return node.get("transactionId").asText();
    }
}
