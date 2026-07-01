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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Transaction-PIN step-up (P1, docs/18): a transfer is rejected unless it carries a valid
 * {@code X-Txn-Authorization} token for the acting user, and no money moves on rejection.
 * The happy path (with a step-up token) is covered by the idempotency/parallel transfer ITs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestSecurity.class)
class StepUpRequiredIT extends AbstractPostgresIT {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private LedgerService ledger;

    @Test
    void transferWithoutStepUpIsForbiddenAndMovesNoMoney() {
        UUID owner = UUID.randomUUID();
        Account source = fundedSource(owner, 50_000L);
        Account dest = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "USD");

        ResponseEntity<String> res = postTransfer(owner, source.getId(), dest.getId(), 10_000L, null);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(ledger.getAccount(source.getId()).getBalance()).isEqualTo(50_000L);
        assertThat(ledger.getAccount(dest.getId()).getBalance()).isZero();
    }

    @Test
    void transferWithAnotherUsersStepUpIsForbidden() {
        UUID owner = UUID.randomUUID();
        Account source = fundedSource(owner, 50_000L);
        Account dest = ledger.createAccount(UUID.randomUUID(), AccountType.USER, "USD");

        // A valid step-up token, but minted for a DIFFERENT subject — must not authorize.
        String foreignStepUp = TestSecurity.stepUpToken(UUID.randomUUID());
        ResponseEntity<String> res = postTransfer(owner, source.getId(), dest.getId(), 10_000L, foreignStepUp);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(ledger.getAccount(source.getId()).getBalance()).isEqualTo(50_000L);
    }

    private Account fundedSource(UUID owner, long amount) {
        Account system = ledger.createAccount(UUID.randomUUID(), AccountType.SYSTEM, "USD");
        Account source = ledger.createAccount(owner, AccountType.USER, "USD");
        ledger.postTransaction(new PostTransactionCommand(
                system.getId(), source.getId(), amount, "USD", TransactionType.DEPOSIT, "seed"));
        return source;
    }

    private ResponseEntity<String> postTransfer(UUID owner, UUID source, UUID dest, long amount, String stepUpToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        headers.setBearerAuth(TestSecurity.userToken(owner));
        if (stepUpToken != null) {
            headers.set("X-Txn-Authorization", stepUpToken);
        }
        String body = """
                {"sourceAccountId":"%s","destinationAccountId":"%s","amount":%d,"currency":"USD","reference":"t"}"""
                .formatted(source, dest, amount);
        return rest.exchange("/api/v1/transfers", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }
}
