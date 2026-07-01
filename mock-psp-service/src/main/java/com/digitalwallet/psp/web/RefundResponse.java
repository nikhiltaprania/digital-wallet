package com.digitalwallet.psp.web;

import com.digitalwallet.psp.domain.Charge;

public record RefundResponse(String chargeId, String status) {
    public static RefundResponse from(Charge c) {
        return new RefundResponse(c.getChargeId(), c.getStatus().name());
    }
}
