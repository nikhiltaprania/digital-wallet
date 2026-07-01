package com.digitalwallet.orchestration.web;

import com.digitalwallet.orchestration.domain.Merchant;
import com.digitalwallet.orchestration.service.MerchantService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Merchant directory + lookup for the payment flow (M-series, docs/17). Under
 * {@code /api/v1/payments/**} (ROLE_USER) so the SPA can list merchants to pick from and
 * validate a merchant identifier before paying.
 */
@RestController
@RequestMapping("/api/v1/payments")
public class MerchantController {

    private final MerchantService merchants;

    public MerchantController(MerchantService merchants) {
        this.merchants = merchants;
    }

    @GetMapping("/merchants")
    public List<MerchantResponse> directory() {
        return merchants.directory().stream().map(MerchantResponse::from).toList();
    }

    @GetMapping("/merchant")
    public MerchantResponse resolve(@RequestParam String identifier) {
        return MerchantResponse.from(merchants.resolve(identifier));
    }

    public record MerchantResponse(String identifier, String name, String category) {
        static MerchantResponse from(Merchant m) {
            return new MerchantResponse(m.getIdentifier(), m.getName(), m.getCategory());
        }
    }
}
