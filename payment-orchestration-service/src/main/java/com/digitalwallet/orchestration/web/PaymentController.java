package com.digitalwallet.orchestration.web;

import com.digitalwallet.orchestration.domain.SagaInstance;
import com.digitalwallet.orchestration.repository.SagaInstanceRepository;
import com.digitalwallet.orchestration.domain.Merchant;
import com.digitalwallet.orchestration.security.AuthSupport;
import com.digitalwallet.orchestration.security.StepUpAuthorization;
import com.digitalwallet.orchestration.service.MerchantService;
import com.digitalwallet.orchestration.service.SagaOrchestrator;
import com.digitalwallet.orchestration.service.StartPaymentCommand;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Payment saga API (docs/04-api-contracts.md). {@code POST /payments} starts the saga
 * and drives it to a terminal state, returning the outcome (COMPLETED / COMPENSATED /
 * FAILED). The {@code Idempotency-Key} makes a repeated request return the same saga.
 */
@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final SagaOrchestrator orchestrator;
    private final SagaInstanceRepository sagas;
    private final MerchantService merchants;
    private final StepUpAuthorization stepUp;

    public PaymentController(SagaOrchestrator orchestrator, SagaInstanceRepository sagas, MerchantService merchants,
                            StepUpAuthorization stepUp) {
        this.orchestrator = orchestrator;
        this.sagas = sagas;
        this.merchants = merchants;
        this.stepUp = stepUp;
    }

    @PostMapping
    public PaymentResponse startPayment(@AuthenticationPrincipal Jwt jwt,
                                        @RequestHeader("Idempotency-Key") String idempotencyKey,
                                        @RequestHeader(value = "X-Txn-Authorization", required = false) String stepUpToken,
                                        @Valid @RequestBody PaymentRequest request) {
        // Second factor: require a fresh PIN-backed step-up token before moving money (P1, docs/18).
        stepUp.require(stepUpToken, jwt.getSubject());
        // Validate the merchant exists before starting the saga (404 if not). The paying user
        // is the authenticated subject; the saga debits only their wallet.
        Merchant merchant = merchants.resolve(request.merchant());
        SagaInstance saga = orchestrator.start(idempotencyKey, new StartPaymentCommand(
                AuthSupport.subject(jwt), request.walletId(), request.amount(), request.currency(),
                merchant.getIdentifier(), merchant.getName(), request.reference()));
        return PaymentResponse.from(saga);
    }

    @GetMapping("/{paymentId}")
    public PaymentResponse getPayment(@PathVariable UUID paymentId) {
        return sagas.findById(paymentId)
                .map(PaymentResponse::from)
                .orElseThrow(() -> new SagaNotFoundException(paymentId));
    }
}
