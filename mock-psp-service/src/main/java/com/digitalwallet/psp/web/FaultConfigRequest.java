package com.digitalwallet.psp.web;

import com.digitalwallet.psp.domain.FaultMode;

public record FaultConfigRequest(
        FaultMode mode,
        long latencyMs,
        Double failureRate
) {
}
