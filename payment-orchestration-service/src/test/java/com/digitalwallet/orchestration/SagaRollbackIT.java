package com.digitalwallet.orchestration;

import com.digitalwallet.orchestration.domain.OutboxEvent;
import com.digitalwallet.orchestration.domain.SagaInstance;
import com.digitalwallet.orchestration.domain.SagaState;
import com.digitalwallet.orchestration.repository.OutboxEventRepository;
import com.digitalwallet.orchestration.service.SagaOrchestrator;
import com.digitalwallet.orchestration.service.StartPaymentCommand;
import com.digitalwallet.orchestration.support.AbstractPostgresIT;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariant I5: a saga that fails after debiting compensates and leaves a clean,
 * terminal record. Downstreams (wallet-ledger, PSP) are stubbed with WireMock so the
 * orchestration state machine and compensation can be driven deterministically; the
 * "books stay balanced" half of I5 is proven by DebitReversalIT against the real ledger.
 */
@SpringBootTest
class SagaRollbackIT extends AbstractPostgresIT {

    static final WireMockServer WIREMOCK = new WireMockServer(options().dynamicPort());

    static {
        WIREMOCK.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("clients.wallet-ledger.url", WIREMOCK::baseUrl);
        registry.add("clients.psp.url", WIREMOCK::baseUrl);
        registry.add("clients.auth.url", WIREMOCK::baseUrl);   // service-token endpoint stubbed below
        // No Kafka in this test: disable the consumer and effectively the publisher.
        registry.add("spring.kafka.bootstrap-servers", () -> "localhost:59999");
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
        registry.add("app.outbox.poll-interval-ms", () -> "600000");
        registry.add("app.saga.recovery-interval-ms", () -> "600000");
    }

    @AfterAll
    static void stopWireMock() {
        WIREMOCK.stop();
    }

    @Autowired
    private SagaOrchestrator orchestrator;

    @Autowired
    private OutboxEventRepository outbox;

    @BeforeEach
    void resetStubs() {
        WIREMOCK.resetAll();
        // The orchestration fetches a service token before calling downstreams.
        WIREMOCK.stubFor(post(urlEqualTo("/auth/token")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"accessToken\":\"test-service-token\",\"tokenType\":\"Bearer\",\"expiresIn\":3600}")));
        // Debit and reversal always succeed at the ledger.
        WIREMOCK.stubFor(post(urlEqualTo("/internal/v1/debits")).willReturn(jsonTxn()));
        WIREMOCK.stubFor(post(urlEqualTo("/internal/v1/reversals")).willReturn(jsonTxn()));
    }

    @Test
    void pspDeclineCompensatesAndEndsCompensated() {
        WIREMOCK.stubFor(post(urlEqualTo("/psp/v1/charges"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"chargeId\":null,\"status\":\"DECLINED\"}")));

        SagaInstance saga = orchestrator.start(UUID.randomUUID().toString(),
                new StartPaymentCommand(UUID.randomUUID(), UUID.randomUUID(), 5_000L, "USD", "amazon@merchant", "Amazon", "order-decline"));

        assertThat(saga.getState()).isEqualTo(SagaState.COMPENSATED);
        // The compensation reversed the debit...
        WIREMOCK.verify(postRequestedFor(urlEqualTo("/internal/v1/debits")));
        WIREMOCK.verify(postRequestedFor(urlEqualTo("/internal/v1/reversals")));
        // ...and a PaymentFailed event is queued in the outbox (same tx as the state change).
        assertThat(outbox.findAll()).anyMatch(e ->
                e.getEventType().equals("PaymentFailed") && e.getAggregateId().equals(saga.getId()));
    }

    @Test
    void pspAuthorizeCompletesPayment() {
        WIREMOCK.stubFor(post(urlEqualTo("/psp/v1/charges"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"chargeId\":\"ch_123\",\"status\":\"AUTHORIZED\"}")));

        SagaInstance saga = orchestrator.start(UUID.randomUUID().toString(),
                new StartPaymentCommand(UUID.randomUUID(), UUID.randomUUID(), 5_000L, "USD", "amazon@merchant", "Amazon", "order-ok"));

        assertThat(saga.getState()).isEqualTo(SagaState.COMPLETED);
        assertThat(saga.getChargeId()).isEqualTo("ch_123");
        // No compensation on the happy path.
        WIREMOCK.verify(0, postRequestedFor(urlEqualTo("/internal/v1/reversals")));
        assertThat(outbox.findAll()).anyMatch(e ->
                e.getEventType().equals("PaymentCompleted") && e.getAggregateId().equals(saga.getId()));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonTxn() {
        return aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"transactionId\":\"" + UUID.randomUUID() + "\"}");
    }
}
