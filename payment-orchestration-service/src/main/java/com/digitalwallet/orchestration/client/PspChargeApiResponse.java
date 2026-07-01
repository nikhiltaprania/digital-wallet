package com.digitalwallet.orchestration.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PspChargeApiResponse(String chargeId, String status, String providerRef) {
}
