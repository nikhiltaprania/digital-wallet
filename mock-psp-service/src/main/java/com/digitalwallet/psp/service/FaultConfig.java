package com.digitalwallet.psp.service;

import com.digitalwallet.psp.domain.FaultMode;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/**
 * The current, mutable fault-injection setting. Updated via the admin endpoint and
 * read on every charge. Thread-safe via volatiles (writes are rare, reads frequent).
 */
@Component
public class FaultConfig {

    private volatile FaultMode mode = FaultMode.NORMAL;
    private volatile long latencyMs = 0;
    private volatile double failureRate = 1.0;   // probability the configured fault applies

    public synchronized void update(FaultMode mode, long latencyMs, double failureRate) {
        this.mode = mode == null ? FaultMode.NORMAL : mode;
        this.latencyMs = Math.max(0, latencyMs);
        this.failureRate = Math.min(1.0, Math.max(0.0, failureRate));
    }

    /** The fault to apply to THIS request (NORMAL if the configured fault doesn't fire). */
    public FaultMode rollForRequest() {
        if (mode == FaultMode.NORMAL) {
            return FaultMode.NORMAL;
        }
        return ThreadLocalRandom.current().nextDouble() < failureRate ? mode : FaultMode.NORMAL;
    }

    public FaultMode getMode() {
        return mode;
    }

    public long getLatencyMs() {
        return latencyMs;
    }

    public double getFailureRate() {
        return failureRate;
    }
}
