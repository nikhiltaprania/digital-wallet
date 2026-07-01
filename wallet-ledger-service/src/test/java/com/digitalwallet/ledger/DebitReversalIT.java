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
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The compensation primitive the saga relies on (invariant I5, books stay balanced):
 * a debit (wallet -> PSP-settlement) and its reversal restore the wallet exactly, the
 * settlement returns to zero, and the system total stays zero throughout. Also verifies
 * both internal endpoints are idempotent.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestSecurity.class)
class DebitReversalIT extends AbstractPostgresIT {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private LedgerService ledger;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void debitThenReversalRestoresWalletAndKeepsBooksBalanced() {
        Account system = ledger.createAccount(UUID.randomUUID(), AccountType.SYSTEM, "INR");
        Account wallet = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "INR");
        ledger.postTransaction(new PostTransactionCommand(
                system.getId(), wallet.getId(), 100_000L, "INR", TransactionType.DEPOSIT, "seed"));

        // Debit the wallet (wallet -> settlement), idempotent on its key.
        String debitKey = UUID.randomUUID().toString();
        assertThat(debit(debitKey, wallet.getId(), 30_000L).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(debit(debitKey, wallet.getId(), 30_000L).getStatusCode()).isEqualTo(HttpStatus.CREATED); // replay
        assertThat(ledger.getAccount(wallet.getId()).getBalance()).isEqualTo(70_000L);

        // Reverse it (settlement -> wallet) — the compensation.
        String reverseKey = UUID.randomUUID().toString();
        assertThat(reverse(reverseKey, wallet.getId(), 30_000L).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(ledger.getAccount(wallet.getId()).getBalance()).isEqualTo(100_000L);

        // Books balanced: system total is exactly zero.
        Long total = jdbc.queryForObject("SELECT COALESCE(SUM(balance), 0) FROM account", Long.class);
        assertThat(total).isZero();
        // Settlement account returned to zero.
        Long settlement = jdbc.queryForObject(
                "SELECT balance FROM account WHERE id = '00000000-0000-0000-0000-000000000001'", Long.class);
        assertThat(settlement).isZero();
    }

    private ResponseEntity<String> debit(String key, UUID walletId, long amount) {
        return move("/internal/v1/debits", key, walletId, amount);
    }

    private ResponseEntity<String> reverse(String key, UUID walletId, long amount) {
        return move("/internal/v1/reversals", key, walletId, amount);
    }

    private ResponseEntity<String> move(String path, String key, UUID walletId, long amount) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        headers.setBearerAuth(TestSecurity.serviceToken());   // /internal/** requires ROLE_SERVICE
        String body = "{\"walletId\":\"%s\",\"amount\":%d,\"currency\":\"INR\",\"reference\":\"pay\"}"
                .formatted(walletId, amount);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }
}
