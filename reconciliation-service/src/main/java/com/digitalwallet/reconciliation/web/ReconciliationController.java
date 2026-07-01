package com.digitalwallet.reconciliation.web;

import com.digitalwallet.reconciliation.repository.DiscrepancyRepository;
import com.digitalwallet.reconciliation.repository.ReconRunRepository;
import com.digitalwallet.reconciliation.service.ReconciliationService;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Operator API for reconciliation (ROLE_ADMIN): trigger a run on demand, browse run
 * history, and drill into the discrepancies of a run to investigate.
 */
@RestController
@RequestMapping("/api/v1/reconciliation")
public class ReconciliationController {

    private final ReconciliationService reconciliation;
    private final ReconRunRepository runs;
    private final DiscrepancyRepository discrepancies;

    public ReconciliationController(ReconciliationService reconciliation, ReconRunRepository runs,
                                    DiscrepancyRepository discrepancies) {
        this.reconciliation = reconciliation;
        this.runs = runs;
        this.discrepancies = discrepancies;
    }

    @PostMapping("/runs")
    public RunResponse trigger() {
        return RunResponse.from(reconciliation.runReconciliation());
    }

    @GetMapping("/runs")
    public List<RunResponse> recentRuns(@RequestParam(defaultValue = "20") int size) {
        int bounded = Math.min(Math.max(size, 1), 100);
        return runs.findAllByOrderByStartedAtDesc(PageRequest.of(0, bounded))
                .map(RunResponse::from).getContent();
    }

    @GetMapping("/runs/{runId}")
    public RunResponse run(@PathVariable UUID runId) {
        return runs.findById(runId).map(RunResponse::from)
                .orElseThrow(() -> new RunNotFoundException(runId));
    }

    @GetMapping("/runs/{runId}/discrepancies")
    public List<DiscrepancyResponse> discrepancies(@PathVariable UUID runId) {
        if (!runs.existsById(runId)) {
            throw new RunNotFoundException(runId);
        }
        return discrepancies.findByRunIdOrderByDetectedAtAsc(runId).stream()
                .map(DiscrepancyResponse::from).toList();
    }
}
