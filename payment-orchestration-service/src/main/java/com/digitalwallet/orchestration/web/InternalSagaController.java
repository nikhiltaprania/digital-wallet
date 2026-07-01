package com.digitalwallet.orchestration.web;

import com.digitalwallet.orchestration.repository.SagaInstanceRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Internal read API for reconciliation (ROLE_SERVICE, not exposed at the gateway).
 * Exposes the recorded saga outcomes so an independent service can re-derive and
 * cross-check them against the ledger and PSP.
 */
@RestController
@RequestMapping("/internal/v1/sagas")
public class InternalSagaController {

    private final SagaInstanceRepository sagas;

    public InternalSagaController(SagaInstanceRepository sagas) {
        this.sagas = sagas;
    }

    @GetMapping
    public List<SagaView> list() {
        return sagas.findAll().stream().map(SagaView::from).toList();
    }
}
