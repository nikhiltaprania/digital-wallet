package com.digitalwallet.reconciliation.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs reconciliation on a schedule (also triggerable on demand via the API). */
@Component
public class ReconciliationScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationScheduler.class);

    private final ReconciliationService reconciliation;

    public ReconciliationScheduler(ReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @Scheduled(initialDelayString = "${app.reconciliation.initial-delay-ms:60000}",
            fixedDelayString = "${app.reconciliation.interval-ms:300000}")
    public void scheduledRun() {
        try {
            reconciliation.runReconciliation();
        } catch (Exception e) {
            log.warn("Scheduled reconciliation failed, will retry next interval: {}", e.toString());
        }
    }
}
