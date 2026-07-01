package com.digitalwallet.reconciliation.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Obtains and caches a SERVICE token (client-credentials) from the auth-server so this
 * service can read the ledger/saga/PSP internal endpoints (docs/08 §3).
 */
@Component
public class ServiceTokenProvider {

    private final RestClient authClient;
    private final String clientId;
    private final String clientSecret;

    private volatile String cachedToken;
    private volatile Instant refreshAfter = Instant.EPOCH;

    public ServiceTokenProvider(@Value("${clients.auth.url:http://localhost:9000}") String authUrl,
                                @Value("${clients.auth.client-id:reconciliation-service}") String clientId,
                                @Value("${clients.auth.client-secret:reconciliation-secret}") String clientSecret) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(5000);
        this.authClient = RestClient.builder().baseUrl(authUrl).requestFactory(factory).build();
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    public synchronized String getToken() {
        if (cachedToken != null && Instant.now().isBefore(refreshAfter)) {
            return cachedToken;
        }
        TokenResponse response = authClient.post()
                .uri("/auth/token")
                .body(Map.of("grantType", "client_credentials",
                        "clientId", clientId, "clientSecret", clientSecret))
                .retrieve()
                .body(TokenResponse.class);
        cachedToken = response.accessToken();
        refreshAfter = Instant.now().plus(Duration.ofSeconds(Math.max(30, response.expiresIn() - 60)));
        return cachedToken;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record TokenResponse(String accessToken, long expiresIn) {
    }
}
