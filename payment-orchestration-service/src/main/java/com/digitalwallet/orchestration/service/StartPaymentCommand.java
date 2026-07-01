package com.digitalwallet.orchestration.service;

import java.util.UUID;

/**
 * {@code ownerId} is the authenticated user the payment acts for (used to authorize the wallet
 * debit); the payment is made TO the validated merchant ({@code merchantIdentifier}/{@code
 * merchantName}). {@code reference} is an optional note.
 */
public record StartPaymentCommand(UUID ownerId, UUID walletId, long amount, String currency,
                                  String merchantIdentifier, String merchantName, String reference) {
}
