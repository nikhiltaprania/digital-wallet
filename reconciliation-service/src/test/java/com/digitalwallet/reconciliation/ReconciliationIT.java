package com.digitalwallet.reconciliation;

import com.digitalwallet.reconciliation.domain.Discrepancy;
import com.digitalwallet.reconciliation.domain.DiscrepancyType;
import com.digitalwallet.reconciliation.domain.ReconRun;
import com.digitalwallet.reconciliation.domain.RunStatus;
import com.digitalwallet.reconciliation.repository.DiscrepancyRepository;
import com.digitalwallet.reconciliation.service.ReconciliationService;
import com.digitalwallet.reconciliation.support.AbstractPostgresIT;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reconciliation correctly passes a consistent set of books and flags a deliberately
 * inconsistent one. The three sources (saga / PSP / ledger) and the auth-server are
 * stubbed with WireMock so the rule engine can be driven deterministically.
 */
@SpringBootTest
class ReconciliationIT extends AbstractPostgresIT {

    static final WireMockServer WIREMOCK = new WireMockServer(options().dynamicPort());

    static {
        WIREMOCK.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("clients.auth.url", WIREMOCK::baseUrl);
        registry.add("clients.orchestration.url", WIREMOCK::baseUrl);
        registry.add("clients.psp.url", WIREMOCK::baseUrl);
        registry.add("clients.ledger.url", WIREMOCK::baseUrl);
        registry.add("spring.kafka.bootstrap-servers", () -> "localhost:59999"); // fire-and-forget; never blocks
        registry.add("spring.kafka.producer.properties.max.block.ms", () -> "1000"); // fail fast, don't hang
        registry.add("app.reconciliation.initial-delay-ms", () -> "600000");      // disable scheduled run
        registry.add("app.reconciliation.interval-ms", () -> "600000");
    }

    @AfterAll
    static void stop() {
        WIREMOCK.stop();
    }

    @Autowired
    private ReconciliationService reconciliation;

    @Autowired
    private DiscrepancyRepository discrepancies;

    @BeforeEach
    void resetStubs() {
        WIREMOCK.resetAll();
        WIREMOCK.stubFor(post(urlEqualTo("/auth/token")).willReturn(json(
                "{\"accessToken\":\"t\",\"tokenType\":\"Bearer\",\"expiresIn\":3600}")));
    }

    @Test
    void consistentBooksProduceNoDiscrepancies() {
        UUID saga = UUID.randomUUID();
        UUID debitTxn = UUID.randomUUID();
        stubSagas("[{\"sagaId\":\"%s\",\"state\":\"COMPLETED\",\"walletId\":\"%s\",\"amount\":5000,"
                .formatted(saga, UUID.randomUUID())
                + "\"currency\":\"USD\",\"debitTransactionId\":\"%s\",\"chargeId\":\"ch_1\",\"reference\":\"o1\"}]"
                .formatted(debitTxn));
        stubCharges("[{\"chargeId\":\"ch_1\",\"idempotencyKey\":\"%s:charge\",\"status\":\"AUTHORIZED\",\"amount\":5000,\"currency\":\"USD\"}]"
                .formatted(saga));
        stubLedger("{\"settlementBalance\":5000,\"totalSystemBalance\":0,\"transactions\":"
                + "[{\"transactionId\":\"%s\",\"type\":\"WITHDRAWAL\",\"status\":\"COMPLETED\",\"amount\":5000,\"reference\":\"o1\"}]}"
                .formatted(debitTxn));

        ReconRun run = reconciliation.runReconciliation();

        assertThat(run.getStatus()).isEqualTo(RunStatus.COMPLETED);
        assertThat(run.getDiscrepancyCount()).isZero();
        assertThat(discrepancies.findByRunIdOrderByDetectedAtAsc(run.getId())).isEmpty();
    }

    @Test
    void anomaliesAreDetected() {
        UUID saga = UUID.randomUUID();
        UUID debitTxn = UUID.randomUUID();
        // COMPLETED saga but the PSP charge is DECLINED, and settlement is short.
        stubSagas("[{\"sagaId\":\"%s\",\"state\":\"COMPLETED\",\"walletId\":\"%s\",\"amount\":5000,"
                .formatted(saga, UUID.randomUUID())
                + "\"currency\":\"USD\",\"debitTransactionId\":\"%s\",\"chargeId\":\"ch_9\",\"reference\":\"bad\"}]"
                .formatted(debitTxn));
        stubCharges("[{\"chargeId\":\"ch_9\",\"idempotencyKey\":\"%s:charge\",\"status\":\"DECLINED\",\"amount\":5000,\"currency\":\"USD\"}]"
                .formatted(saga));
        stubLedger("{\"settlementBalance\":0,\"totalSystemBalance\":0,\"transactions\":"
                + "[{\"transactionId\":\"%s\",\"type\":\"WITHDRAWAL\",\"status\":\"COMPLETED\",\"amount\":5000,\"reference\":\"bad\"}]}"
                .formatted(debitTxn));

        ReconRun run = reconciliation.runReconciliation();

        List<Discrepancy> found = discrepancies.findByRunIdOrderByDetectedAtAsc(run.getId());
        assertThat(found).extracting(Discrepancy::getType)
                .contains(DiscrepancyType.COMPLETED_WITHOUT_AUTHORIZED_CHARGE,
                        DiscrepancyType.SETTLEMENT_IMBALANCE);
        assertThat(run.getDiscrepancyCount()).isEqualTo(found.size());
    }

    private void stubSagas(String body) {
        WIREMOCK.stubFor(get(urlEqualTo("/internal/v1/sagas")).willReturn(json(body)));
    }

    private void stubCharges(String body) {
        WIREMOCK.stubFor(get(urlEqualTo("/psp/v1/charges")).willReturn(json(body)));
    }

    private void stubLedger(String body) {
        WIREMOCK.stubFor(get(urlEqualTo("/internal/v1/reconciliation/summary")).willReturn(json(body)));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(String body) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
    }
}
