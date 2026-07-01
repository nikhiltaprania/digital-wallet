package com.digitalwallet.psp;

import com.digitalwallet.psp.web.ChargeResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Verifies the Mock PSP's behaviour: idempotency, fault injection, refund (with auth). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestSecurity.class)
class MockPspIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void chargesAreAuthorizedAndIdempotent() {
        setFault("NORMAL", 0);
        String key = UUID.randomUUID().toString();

        ResponseEntity<ChargeResponse> first = charge(key, 5000);
        ResponseEntity<ChargeResponse> repeat = charge(key, 5000);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody().status()).isEqualTo("AUTHORIZED");
        // Same idempotency key -> same charge (never double-billed).
        assertThat(repeat.getBody().chargeId()).isEqualTo(first.getBody().chargeId());
    }

    @Test
    void declineFaultProducesDeclinedCharge() {
        setFault("DECLINE", 0);
        ResponseEntity<ChargeResponse> response = charge(UUID.randomUUID().toString(), 5000);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().status()).isEqualTo("DECLINED");
    }

    @Test
    void errorFaultProducesServerError() {
        setFault("ERROR_500", 0);
        ResponseEntity<String> response = chargeRaw(UUID.randomUUID().toString(), 5000);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    void authorizedChargeCanBeRefunded() {
        setFault("NORMAL", 0);
        ResponseEntity<ChargeResponse> charge = charge(UUID.randomUUID().toString(), 7000);
        String chargeId = charge.getBody().chargeId();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(TestSecurity.serviceToken());
        ResponseEntity<String> refund = rest.exchange("/psp/v1/charges/{id}/refund", HttpMethod.POST,
                new HttpEntity<>(headers), String.class, chargeId);
        assertThat(refund.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refund.getBody()).contains("REFUNDED");
    }

    private void setFault(String mode, long latencyMs) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(TestSecurity.adminToken());   // fault-injection requires ROLE_ADMIN
        String body = "{\"mode\":\"%s\",\"latencyMs\":%d,\"failureRate\":1.0}".formatted(mode, latencyMs);
        rest.postForEntity("/psp/admin/v1/fault-config", new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<ChargeResponse> charge(String key, long amount) {
        return rest.exchange("/psp/v1/charges", org.springframework.http.HttpMethod.POST,
                chargeEntity(key, amount), ChargeResponse.class);
    }

    private ResponseEntity<String> chargeRaw(String key, long amount) {
        return rest.exchange("/psp/v1/charges", org.springframework.http.HttpMethod.POST,
                chargeEntity(key, amount), String.class);
    }

    private HttpEntity<String> chargeEntity(String key, long amount) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        headers.setBearerAuth(TestSecurity.serviceToken());   // charges require ROLE_SERVICE
        return new HttpEntity<>("{\"amount\":%d,\"currency\":\"USD\",\"reference\":\"r\"}".formatted(amount), headers);
    }
}
