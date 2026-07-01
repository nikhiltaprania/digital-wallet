package com.digitalwallet.reconciliation.client;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

/** Gathers the three independent snapshots the reconciliation rule engine compares. */
@Component
public class SourceClient {

    private final RestClient orchestration;
    private final RestClient psp;
    private final RestClient ledger;

    public SourceClient(RestClient orchestrationRestClient, RestClient pspRestClient, RestClient ledgerRestClient) {
        this.orchestration = orchestrationRestClient;
        this.psp = pspRestClient;
        this.ledger = ledgerRestClient;
    }

    public List<SagaView> fetchSagas() {
        return orchestration.get().uri("/internal/v1/sagas").retrieve()
                .body(new ParameterizedTypeReference<List<SagaView>>() { });
    }

    public List<ChargeView> fetchCharges() {
        return psp.get().uri("/psp/v1/charges").retrieve()
                .body(new ParameterizedTypeReference<List<ChargeView>>() { });
    }

    public LedgerSummary fetchLedgerSummary() {
        return ledger.get().uri("/internal/v1/reconciliation/summary").retrieve().body(LedgerSummary.class);
    }
}
