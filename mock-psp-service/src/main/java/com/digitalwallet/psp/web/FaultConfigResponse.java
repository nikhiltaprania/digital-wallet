package com.digitalwallet.psp.web;

import com.digitalwallet.psp.domain.FaultMode;

public record FaultConfigResponse(FaultMode mode, long latencyMs, double failureRate) {
}
