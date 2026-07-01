package com.digitalwallet.ledger.web.dto;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.Vpa;

/**
 * The public display identity of a transfer recipient (C-series, docs/17): the name, the
 * shareable VPA ({@code alice@wallet}, P2 docs/18), and the wallet number — enough for the
 * sender to confirm "who", without exposing internal UUIDs.
 */
public record RecipientResponse(String name, String vpa, String walletNumber) {
    public static RecipientResponse from(Account a) {
        return new RecipientResponse(a.getOwnerName(), Vpa.forUser(a.getOwnerName()), a.getWalletNumber());
    }
}
