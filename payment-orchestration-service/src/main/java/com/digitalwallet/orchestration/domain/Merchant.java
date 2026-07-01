package com.digitalwallet.orchestration.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * A registered merchant — the business a payment is made TO (docs/17, M-series). A payment is
 * User→Merchant (open-loop: authorized via the PSP and settled to the merchant externally),
 * which is why a merchant is identified and validated but does not hold a platform wallet (a
 * transfer, by contrast, is User→User between platform wallets). The {@code identifier} is a
 * UPI-like handle the user pays to, e.g. {@code amazon@merchant}.
 */
@Entity
@Table(name = "merchant")
public class Merchant {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String identifier;

    @Column(nullable = false)
    private String name;

    @Column
    private String category;

    @Column(nullable = false)
    private boolean active;

    protected Merchant() {
    }

    public UUID getId() {
        return id;
    }

    public String getIdentifier() {
        return identifier;
    }

    public String getName() {
        return name;
    }

    public String getCategory() {
        return category;
    }

    public boolean isActive() {
        return active;
    }
}
