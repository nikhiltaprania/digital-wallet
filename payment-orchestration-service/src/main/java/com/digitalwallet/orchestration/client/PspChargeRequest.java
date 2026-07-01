package com.digitalwallet.orchestration.client;

public record PspChargeRequest(long amount, String currency, String reference) {
}
