package com.digitalwallet.ledger.domain;

/**
 * UPI-style Virtual Payment Address (P2, docs/18). A human, shareable handle that addresses a
 * user without exposing internal ids: {@code alice@wallet}. It is <em>derived</em> from the
 * unique username (owner name) — no extra storage, no sync risk — so every registered user has
 * a unique VPA implicitly. Merchants use the same namespace with a {@code merchant.} prefix
 * ({@code merchant.amazon@wallet}); a merchant address is therefore never a valid transfer
 * recipient (you <em>pay</em> a merchant, you don't <em>transfer</em> to one).
 */
public final class Vpa {

    /** The single namespace suffix for this platform. */
    public static final String DOMAIN = "@wallet";
    private static final String MERCHANT_PREFIX = "merchant.";

    private Vpa() {
    }

    /** The user's VPA, or null if the wallet has no denormalized owner name (pre-B1 rows). */
    public static String forUser(String ownerName) {
        return (ownerName == null || ownerName.isBlank()) ? null : ownerName + DOMAIN;
    }

    /** True if the handle looks like a VPA in this namespace ({@code something@wallet}). */
    public static boolean isVpa(String handle) {
        return handle != null && handle.toLowerCase().endsWith(DOMAIN);
    }

    /** The local part of a VPA ({@code alice@wallet} → {@code alice}); assumes {@link #isVpa}. */
    public static String localPart(String handle) {
        return handle.substring(0, handle.length() - DOMAIN.length());
    }

    /** True if a VPA's local part is a merchant address ({@code merchant.x}). */
    public static boolean isMerchantLocalPart(String localPart) {
        return localPart != null && localPart.toLowerCase().startsWith(MERCHANT_PREFIX);
    }
}
