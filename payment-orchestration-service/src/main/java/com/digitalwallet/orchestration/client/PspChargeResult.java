package com.digitalwallet.orchestration.client;

/** The orchestrator's view of a PSP charge attempt. */
public record PspChargeResult(boolean authorized, String chargeId, String detail) {

    public static PspChargeResult authorized(String chargeId) {
        return new PspChargeResult(true, chargeId, "AUTHORIZED");
    }

    public static PspChargeResult declined(String detail) {
        return new PspChargeResult(false, null, detail);
    }
}
