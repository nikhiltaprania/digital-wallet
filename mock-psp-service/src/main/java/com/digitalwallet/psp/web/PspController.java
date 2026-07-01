package com.digitalwallet.psp.web;

import com.digitalwallet.psp.domain.Charge;
import com.digitalwallet.psp.service.PspService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External-provider charge API (docs/04-api-contracts.md). Idempotent on Idempotency-Key. */
@RestController
@RequestMapping("/psp/v1/charges")
public class PspController {

    private final PspService psp;

    public PspController(PspService psp) {
        this.psp = psp;
    }

    @PostMapping
    public ChargeResponse charge(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                 @Valid @RequestBody ChargeRequest request) {
        Charge charge = psp.charge(idempotencyKey, request.amount(), request.currency(), request.reference());
        return ChargeResponse.from(charge);
    }

    @GetMapping
    public java.util.List<ChargeResponse> list() {
        return psp.all().stream().map(ChargeResponse::from).toList();
    }

    @GetMapping("/{chargeId}")
    public ChargeResponse get(@PathVariable String chargeId) {
        return ChargeResponse.from(psp.find(chargeId));
    }

    @PostMapping("/{chargeId}/refund")
    public RefundResponse refund(@PathVariable String chargeId) {
        return RefundResponse.from(psp.refund(chargeId));
    }
}
