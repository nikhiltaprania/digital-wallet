package com.digitalwallet.orchestration.service;

import com.digitalwallet.orchestration.domain.Merchant;
import com.digitalwallet.orchestration.repository.MerchantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Merchant directory + validation (M-series, docs/17). */
@Service
public class MerchantService {

    private final MerchantRepository merchants;

    public MerchantService(MerchantRepository merchants) {
        this.merchants = merchants;
    }

    public List<Merchant> directory() {
        return merchants.findByActiveTrueOrderByName();
    }

    /** Validate a merchant identifier exists (and is active), or 404. */
    public Merchant resolve(String identifier) {
        return merchants.findByIdentifierIgnoreCaseAndActiveTrue(identifier == null ? "" : identifier.trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Merchant not found: " + identifier));
    }
}
