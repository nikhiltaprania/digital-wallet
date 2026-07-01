package com.digitalwallet.reconciliation.service;

import com.digitalwallet.reconciliation.client.ChargeView;
import com.digitalwallet.reconciliation.client.LedgerSummary;
import com.digitalwallet.reconciliation.client.SagaView;
import com.digitalwallet.reconciliation.client.SourceClient;
import com.digitalwallet.reconciliation.domain.Discrepancy;
import com.digitalwallet.reconciliation.domain.DiscrepancyType;
import com.digitalwallet.reconciliation.domain.ReconRun;
import com.digitalwallet.reconciliation.domain.Severity;
import com.digitalwallet.reconciliation.repository.DiscrepancyRepository;
import com.digitalwallet.reconciliation.repository.ReconRunRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The reconciliation rule engine. Re-derives the books from three independent sources
 * (saga / ledger / PSP) and records every anomaly as a discrepancy. Read-only against
 * the sources; the only state it owns is its runs + discrepancies.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final SourceClient sources;
    private final ReconRunRepository runs;
    private final DiscrepancyRepository discrepancies;
    private final ReconciliationEventPublisher events;
    private final MeterRegistry metrics;

    public ReconciliationService(SourceClient sources, ReconRunRepository runs,
                                 DiscrepancyRepository discrepancies,
                                 ReconciliationEventPublisher events, MeterRegistry metrics) {
        this.sources = sources;
        this.runs = runs;
        this.discrepancies = discrepancies;
        this.events = events;
        this.metrics = metrics;
    }

    public ReconRun runReconciliation() {
        ReconRun run = runs.save(ReconRun.started());
        try {
            List<SagaView> sagas = sources.fetchSagas();
            List<ChargeView> charges = sources.fetchCharges();
            LedgerSummary ledger = sources.fetchLedgerSummary();

            long expectedSettlement = sagas.stream()
                    .filter(s -> "COMPLETED".equals(s.state()))
                    .mapToLong(SagaView::amount).sum();

            List<Discrepancy> found = check(run.getId(), sagas, charges, ledger, expectedSettlement);
            discrepancies.saveAll(found);

            run.complete(sagas.size(), charges.size(), found.size(),
                    ledger.settlementBalance(), expectedSettlement);
            runs.save(run);

            metrics.counter("reconciliation_runs_total", "status", "COMPLETED").increment();
            found.forEach(d -> metrics.counter("reconciliation_discrepancies_total",
                    "type", d.getType().name()).increment());
            events.publishCompleted(run, found);
            log.info("Reconciliation run {} complete: {} sagas, {} charges, {} discrepancies",
                    run.getId(), sagas.size(), charges.size(), found.size());
            return run;
        } catch (Exception e) {
            run.fail();
            runs.save(run);
            metrics.counter("reconciliation_runs_total", "status", "FAILED").increment();
            log.error("Reconciliation run {} failed: {}", run.getId(), e.toString());
            throw new ReconciliationException("Reconciliation run failed", e);
        }
    }

    private List<Discrepancy> check(UUID runId, List<SagaView> sagas, List<ChargeView> charges,
                                    LedgerSummary ledger, long expectedSettlement) {
        Map<UUID, LedgerSummary.LedgerTxn> ledgerByTxn = ledger.transactions().stream()
                .collect(Collectors.toMap(LedgerSummary.LedgerTxn::transactionId, Function.identity(), (a, b) -> a));
        Map<String, ChargeView> chargeById = charges.stream()
                .filter(c -> c.chargeId() != null)
                .collect(Collectors.toMap(ChargeView::chargeId, Function.identity(), (a, b) -> a));
        Map<UUID, SagaView> sagaById = sagas.stream()
                .collect(Collectors.toMap(SagaView::sagaId, Function.identity(), (a, b) -> a));

        List<Discrepancy> out = new ArrayList<>();

        for (SagaView saga : sagas) {
            switch (saga.state()) {
                case "COMPLETED" -> checkCompleted(runId, saga, ledgerByTxn, chargeById, out);
                case "COMPENSATED" -> checkCompensated(runId, saga, chargeById, out);
                default -> { /* non-terminal sagas are handled by the recovery sweep */ }
            }
        }

        // Orphan charges: an AUTHORIZED charge whose saga no longer exists.
        for (ChargeView charge : charges) {
            if ("AUTHORIZED".equals(charge.status())) {
                UUID sagaId = sagaIdOf(charge.idempotencyKey());
                if (sagaId != null && !sagaById.containsKey(sagaId)) {
                    out.add(Discrepancy.of(runId, DiscrepancyType.ORPHAN_CHARGE, Severity.WARNING,
                            sagaId, charge.chargeId(),
                            "AUTHORIZED charge " + charge.chargeId() + " has no matching saga"));
                }
            }
        }

        // Settlement position must equal the sum of completed payments.
        if (ledger.settlementBalance() != expectedSettlement) {
            out.add(Discrepancy.of(runId, DiscrepancyType.SETTLEMENT_IMBALANCE, Severity.CRITICAL, null, null,
                    "Settlement balance " + ledger.settlementBalance() + " != expected " + expectedSettlement));
        }
        // The double-entry invariant: all balances must sum to zero.
        if (ledger.totalSystemBalance() != 0) {
            out.add(Discrepancy.of(runId, DiscrepancyType.LEDGER_NOT_BALANCED, Severity.CRITICAL, null, null,
                    "Sum of all account balances is " + ledger.totalSystemBalance() + " (expected 0)"));
        }
        return out;
    }

    private void checkCompleted(UUID runId, SagaView saga, Map<UUID, LedgerSummary.LedgerTxn> ledgerByTxn,
                                Map<String, ChargeView> chargeById, List<Discrepancy> out) {
        LedgerSummary.LedgerTxn debit = saga.debitTransactionId() == null ? null
                : ledgerByTxn.get(saga.debitTransactionId());
        if (debit == null) {
            out.add(Discrepancy.of(runId, DiscrepancyType.COMPLETED_WITHOUT_LEDGER_DEBIT, Severity.CRITICAL,
                    saga.sagaId(), null, "Completed saga has no matching ledger debit"));
        } else if (debit.amount() != saga.amount()) {
            out.add(Discrepancy.of(runId, DiscrepancyType.AMOUNT_MISMATCH, Severity.CRITICAL,
                    saga.sagaId(), null, "Saga amount " + saga.amount() + " != ledger debit " + debit.amount()));
        }

        ChargeView charge = saga.chargeId() == null ? null : chargeById.get(saga.chargeId());
        if (charge == null || !"AUTHORIZED".equals(charge.status())) {
            out.add(Discrepancy.of(runId, DiscrepancyType.COMPLETED_WITHOUT_AUTHORIZED_CHARGE, Severity.CRITICAL,
                    saga.sagaId(), saga.chargeId(),
                    "Completed saga has no AUTHORIZED PSP charge (" + (charge == null ? "missing" : charge.status()) + ")"));
        } else if (charge.amount() != saga.amount()) {
            out.add(Discrepancy.of(runId, DiscrepancyType.AMOUNT_MISMATCH, Severity.CRITICAL,
                    saga.sagaId(), charge.chargeId(),
                    "Saga amount " + saga.amount() + " != PSP charge " + charge.amount()));
        }
    }

    private void checkCompensated(UUID runId, SagaView saga, Map<String, ChargeView> chargeById,
                                  List<Discrepancy> out) {
        ChargeView charge = saga.chargeId() == null ? null : chargeById.get(saga.chargeId());
        if (charge != null && "AUTHORIZED".equals(charge.status())) {
            out.add(Discrepancy.of(runId, DiscrepancyType.COMPENSATED_WITH_ACTIVE_CHARGE, Severity.CRITICAL,
                    saga.sagaId(), charge.chargeId(),
                    "Compensated saga still has an AUTHORIZED charge (provider not refunded)"));
        }
    }

    private static UUID sagaIdOf(String idempotencyKey) {
        if (idempotencyKey == null) {
            return null;
        }
        try {
            return UUID.fromString(idempotencyKey.split(":")[0]);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
