package com.digitalwallet.psp.web;

import com.digitalwallet.psp.domain.FaultMode;
import com.digitalwallet.psp.service.FaultConfig;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operator endpoint to inject faults on demand — the lever that drives the
 * circuit-breaker, retry, timeout, and saga-rollback demos. (In production this would
 * require ROLE_ADMIN; auth is wired in the security phase.)
 */
@RestController
@RequestMapping("/psp/admin/v1/fault-config")
public class PspAdminController {

    private final FaultConfig faultConfig;

    public PspAdminController(FaultConfig faultConfig) {
        this.faultConfig = faultConfig;
    }

    @PostMapping
    public FaultConfigResponse update(@RequestBody FaultConfigRequest request) {
        faultConfig.update(
                request.mode() == null ? FaultMode.NORMAL : request.mode(),
                request.latencyMs(),
                request.failureRate() == null ? 1.0 : request.failureRate());
        return current();
    }

    @GetMapping
    public FaultConfigResponse current() {
        return new FaultConfigResponse(faultConfig.getMode(), faultConfig.getLatencyMs(), faultConfig.getFailureRate());
    }
}
