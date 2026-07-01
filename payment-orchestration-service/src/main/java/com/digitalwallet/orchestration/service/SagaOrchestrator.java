package com.digitalwallet.orchestration.service;

import com.digitalwallet.orchestration.client.PspChargeResult;
import com.digitalwallet.orchestration.client.PspClient;
import com.digitalwallet.orchestration.client.WalletLedgerClient;
import com.digitalwallet.orchestration.domain.OutboxEvent;
import com.digitalwallet.orchestration.domain.SagaInstance;
import com.digitalwallet.orchestration.observability.OrchestrationMetrics;
import com.digitalwallet.orchestration.repository.OutboxEventRepository;
import com.digitalwallet.orchestration.repository.SagaInstanceRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Drives the PSP-payment saga (docs/06-saga-state-machine.md). Each transition is a
 * small local transaction that persists the new state (and, at terminal states, the
 * outbox event) atomically; external calls happen BETWEEN transitions. Because the
 * external steps are idempotent (keyed by saga id), re-driving a saga after a crash is
 * safe — which is exactly what the recovery sweep relies on.
 */
@Service
public class SagaOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(SagaOrchestrator.class);

    private final SagaInstanceRepository sagas;
    private final OutboxEventRepository outbox;
    private final WalletLedgerClient walletLedger;
    private final PspClient psp;
    private final ObjectMapper objectMapper;
    private final Tracer tracer;
    private final OrchestrationMetrics metrics;
    private final TransactionTemplate tx;

    public SagaOrchestrator(SagaInstanceRepository sagas,
                            OutboxEventRepository outbox,
                            WalletLedgerClient walletLedger,
                            PspClient psp,
                            ObjectMapper objectMapper,
                            Tracer tracer,
                            OrchestrationMetrics metrics,
                            PlatformTransactionManager txManager) {
        this.sagas = sagas;
        this.outbox = outbox;
        this.walletLedger = walletLedger;
        this.psp = psp;
        this.objectMapper = objectMapper;
        this.tracer = tracer;
        this.metrics = metrics;
        this.tx = new TransactionTemplate(txManager);
    }

    /** Starts (or, for a repeated idempotency key, resumes) a payment saga and drives it to a terminal state. */
    public SagaInstance start(String idempotencyKey, StartPaymentCommand cmd) {
        SagaInstance saga = findOrCreate(idempotencyKey, cmd);
        drive(saga.getId());
        return sagas.findById(saga.getId()).orElseThrow();
    }

    private SagaInstance findOrCreate(String idempotencyKey, StartPaymentCommand cmd) {
        Optional<SagaInstance> existing = sagas.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return tx.execute(s -> sagas.saveAndFlush(SagaInstance.start(
                    idempotencyKey, cmd.ownerId(), cmd.walletId(), cmd.amount(), cmd.currency(),
                    cmd.merchantIdentifier(), cmd.merchantName(), cmd.reference())));
        } catch (DataIntegrityViolationException race) {
            // Concurrent start with the same key — the other request won.
            return sagas.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> race);
        }
    }

    /** Idempotently advances the saga from its persisted state to a terminal state. */
    public void drive(UUID sagaId) {
        SagaInstance saga = sagas.findById(sagaId).orElseThrow();
        while (!saga.getState().isTerminal()) {
            switch (saga.getState()) {
                case STARTED -> debitStep(saga);
                case WALLET_DEBITED -> pspStep(saga);
                case PSP_CONFIRMED -> completeStep(saga);
                case COMPENSATING -> compensateStep(saga);
                default -> { return; }
            }
            saga = sagas.findById(sagaId).orElseThrow();
        }
    }

    private void debitStep(SagaInstance saga) {
        try {
            // The ledger statement shows the merchant as the payee (e.g. "Amazon — order #1").
            String note = saga.getReference();
            String debitRef = saga.getMerchantName() == null ? note
                    : saga.getMerchantName() + (note == null || note.isBlank() ? "" : " — " + note);
            UUID debitTxnId = walletLedger.debit(saga.getOwnerId(), saga.getWalletId(), saga.getAmount(),
                    saga.getCurrency(), debitRef, saga.getId() + ":debit");
            tx.executeWithoutResult(s ->
                    sagas.findById(saga.getId()).orElseThrow().walletDebited(debitTxnId));
        } catch (RestClientException e) {
            // Debit rejected (e.g. insufficient funds) — no money moved, no compensation needed.
            log.warn("Saga {} debit failed: {}", saga.getId(), e.toString());
            failStep(saga.getId(), "Debit failed: " + e.getMessage());
        }
    }

    private void pspStep(SagaInstance saga) {
        PspChargeResult result = psp.charge(saga.getAmount(), saga.getCurrency(),
                saga.getReference(), saga.getId() + ":charge");
        if (result.authorized()) {
            tx.executeWithoutResult(s ->
                    sagas.findById(saga.getId()).orElseThrow().pspConfirmed(result.chargeId()));
        } else {
            log.info("Saga {} PSP not authorized ({}) -> compensating", saga.getId(), result.detail());
            tx.executeWithoutResult(s ->
                    sagas.findById(saga.getId()).orElseThrow().compensating("PSP: " + result.detail()));
        }
    }

    private void completeStep(SagaInstance saga) {
        tx.executeWithoutResult(s -> {
            SagaInstance fresh = sagas.findById(saga.getId()).orElseThrow();
            fresh.completed();
            outbox.save(buildEvent(fresh, "PaymentCompleted"));
            // Also notify the merchant they were paid (M-series). Both rows commit together.
            if (fresh.getMerchantIdentifier() != null) {
                outbox.save(buildMerchantEvent(fresh));
            }
        });
        metrics.paymentOutcome("COMPLETED");
    }

    private void compensateStep(SagaInstance saga) {
        // Reverse the debit (idempotent). Skip if the debit never happened.
        if (saga.getDebitTxnId() != null) {
            walletLedger.reverse(saga.getWalletId(), saga.getAmount(), saga.getCurrency(),
                    "reversal:" + saga.getReference(), saga.getId() + ":reverse");
        }
        tx.executeWithoutResult(s -> {
            SagaInstance fresh = sagas.findById(saga.getId()).orElseThrow();
            fresh.compensated();
            outbox.save(buildEvent(fresh, "PaymentFailed"));
        });
        metrics.paymentOutcome("COMPENSATED");
    }

    private void failStep(UUID sagaId, String reason) {
        tx.executeWithoutResult(s -> {
            SagaInstance fresh = sagas.findById(sagaId).orElseThrow();
            fresh.failed(reason);
            outbox.save(buildEvent(fresh, "PaymentFailed"));
        });
        metrics.paymentOutcome("FAILED");
    }

    private OutboxEvent buildEvent(SagaInstance saga, String eventType) {
        SagaEventPayload payload = new SagaEventPayload(saga.getId(), saga.getOwnerId(), saga.getWalletId(),
                saga.getAmount(), saga.getCurrency(), saga.getState().name(), saga.getReference(),
                saga.getFailureReason(), saga.getMerchantName(), saga.getMerchantIdentifier());
        return OutboxEvent.pending(saga.getId(), eventType, 1, toJson(payload), toJson(traceHeaders(saga)));
    }

    /** The merchant-facing "you were paid" event, targeting the merchant identifier (M-series). */
    private OutboxEvent buildMerchantEvent(SagaInstance saga) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("userId", saga.getMerchantIdentifier());
        payload.put("merchantName", saga.getMerchantName());
        payload.put("amount", saga.getAmount());
        payload.put("currency", saga.getCurrency());
        payload.put("reference", saga.getReference());
        return OutboxEvent.pending(saga.getId(), "MerchantPaymentReceived", 1, toJson(payload), toJson(traceHeaders(saga)));
    }

    /** Capture the current trace context so the async publish + consume stays part of THIS
     *  payment's trace (docs/09 §1): stored in the outbox row, replayed as the Kafka header. */
    private Map<String, String> traceHeaders(SagaInstance saga) {
        Map<String, String> headers = new HashMap<>();
        headers.put("sagaId", saga.getId().toString());
        TraceContext ctx = tracer.currentTraceContext().context();
        if (ctx != null) {
            headers.put("traceparent", "00-" + ctx.traceId() + "-" + ctx.spanId() + "-01");
        }
        return headers;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize event", e);
        }
    }
}
