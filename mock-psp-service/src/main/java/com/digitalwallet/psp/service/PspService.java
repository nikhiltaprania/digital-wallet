package com.digitalwallet.psp.service;

import com.digitalwallet.psp.domain.Charge;
import com.digitalwallet.psp.domain.FaultMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory PSP. Charges are idempotent on the {@code Idempotency-Key} (a real PSP is
 * too) so a retried/duplicated charge does not double-bill — which lets the saga query
 * rather than guess after a timeout. Fault injection ({@link FaultConfig}) drives the
 * resilience and compensation demos.
 */
@Service
public class PspService {

    private static final Logger log = LoggerFactory.getLogger(PspService.class);

    private final FaultConfig faultConfig;
    private final ConcurrentHashMap<String, Charge> byIdempotencyKey = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Charge> byChargeId = new ConcurrentHashMap<>();

    public PspService(FaultConfig faultConfig) {
        this.faultConfig = faultConfig;
    }

    public Charge charge(String idempotencyKey, long amount, String currency, String reference) {
        Charge existing = byIdempotencyKey.get(idempotencyKey);
        if (existing != null) {
            return existing;   // idempotent replay — never double-bill
        }

        FaultMode fault = faultConfig.rollForRequest();
        switch (fault) {
            case LATENCY, TIMEOUT -> sleep(faultConfig.getLatencyMs());
            case ERROR_500 -> throw new PspException("Injected provider error");
            default -> { /* NORMAL / DECLINE handled below */ }
        }

        Charge.Status status = (fault == FaultMode.DECLINE) ? Charge.Status.DECLINED : Charge.Status.AUTHORIZED;
        Charge charge = new Charge(
                UUID.randomUUID().toString(), idempotencyKey, amount, currency, reference,
                "psp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16), status);

        Charge raced = byIdempotencyKey.putIfAbsent(idempotencyKey, charge);
        if (raced != null) {
            return raced;      // a concurrent duplicate won — return its result
        }
        byChargeId.put(charge.getChargeId(), charge);
        log.info("PSP charge {} for key {} -> {}", charge.getChargeId(), idempotencyKey, status);
        return charge;
    }

    public Charge refund(String chargeId) {
        Charge charge = byChargeId.get(chargeId);
        if (charge == null) {
            throw new ChargeNotFoundException(chargeId);
        }
        // Idempotent: refunding an already-refunded charge is a no-op.
        charge.markRefunded();
        log.info("PSP refund for charge {}", chargeId);
        return charge;
    }

    public Charge find(String chargeId) {
        Charge charge = byChargeId.get(chargeId);
        if (charge == null) {
            throw new ChargeNotFoundException(chargeId);
        }
        return charge;
    }

    /** All charges — read by reconciliation to cross-check against ledger + sagas. */
    public java.util.Collection<Charge> all() {
        return byChargeId.values();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PspException("Interrupted while simulating latency");
        }
    }
}
