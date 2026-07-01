package com.digitalwallet.psp.web;

import com.digitalwallet.psp.domain.Charge;

public record ChargeResponse(
        String chargeId,
        String idempotencyKey,
        String status,
        String providerRef,
        long amount,
        String currency
) {
    public static ChargeResponse from(Charge c) {
        return new ChargeResponse(c.getChargeId(), c.getIdempotencyKey(), c.getStatus().name(),
                c.getProviderRef(), c.getAmount(), c.getCurrency());
    }
}
