package com.digitalwallet.orchestration.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Obtains and caches a SERVICE access token (client-credentials grant) from the
 * auth-server, so the orchestration can authenticate to the ledger's /internal endpoints
 * and the PSP. Refreshed shortly before expiry (docs/08 §3, inter-service trust).
 */
@Component
public class ServiceTokenProvider {

    private final RestClient authClient;
    private final String clientId;
    private final String clientSecret;

    private volatile String cachedToken;
    private volatile Instant refreshAfter = Instant.EPOCH;

    public ServiceTokenProvider(@Value("${clients.auth.url:http://localhost:9000}") String authUrl,
                                @Value("${clients.auth.client-id:orchestration-service}") String clientId,
                                @Value("${clients.auth.client-secret:orchestration-secret}") String clientSecret) {
        // Explicit HTTP/1.1 factory: behaviour must not depend on which HTTP client
        // happens to be on the classpath (the JDK client negotiates HTTP/2).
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
        // Refresh a minute before the token actually expires.
        refreshAfter = Instant.now().plus(Duration.ofSeconds(Math.max(30, response.expiresIn() - 60)));
        return cachedToken;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record TokenResponse(String accessToken, long expiresIn) {
    }
}
