package com.digitalwallet.orchestration.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Calls the Mock PSP, guarded by Resilience4j: a read timeout on the client, bounded
 * {@code @Retry} for transient errors, and a {@code @CircuitBreaker} that fails fast
 * under sustained failure. The fallback (on the OUTERMOST aspect, {@code @Retry}, so
 * retries actually happen before falling back) turns any exhausted failure into a
 * declined result — the saga then compensates rather than guessing whether money moved
 * (docs/06 §6). A business DECLINE (HTTP 200) is not an exception, so it is not retried.
 */
@Component
public class PspClient {

    private static final Logger log = LoggerFactory.getLogger(PspClient.class);

    private final RestClient psp;

    public PspClient(RestClient pspRestClient) {
        this.psp = pspRestClient;
    }

    @CircuitBreaker(name = "psp")
    @Retry(name = "psp", fallbackMethod = "chargeFallback")
    public PspChargeResult charge(long amount, String currency, String reference, String idempotencyKey) {
        PspChargeApiResponse response = psp.post()
                .uri("/psp/v1/charges")
                .header("Idempotency-Key", idempotencyKey)
                .body(new PspChargeRequest(amount, currency, reference))
                .retrieve()
                .body(PspChargeApiResponse.class);

        if (response != null && "AUTHORIZED".equals(response.status())) {
            return PspChargeResult.authorized(response.chargeId());
        }
        return PspChargeResult.declined("PSP_" + (response == null ? "NULL" : response.status()));
    }

    @SuppressWarnings("unused") // referenced by @Retry(fallbackMethod = "chargeFallback")
    private PspChargeResult chargeFallback(long amount, String currency, String reference,
                                           String idempotencyKey, Throwable t) {
        log.warn("PSP charge failed for key {} -> compensating: {}", idempotencyKey, t.toString());
        return PspChargeResult.declined("PSP_UNAVAILABLE:" + t.getClass().getSimpleName());
    }
}
