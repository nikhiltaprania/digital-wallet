package com.digitalwallet.orchestration.config;

import com.digitalwallet.orchestration.client.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * RestClients for the two downstreams. Each carries a SERVICE bearer token (so the
 * ledger's /internal endpoints and the PSP can authorize the caller), and the PSP client
 * has a short read timeout so an injected TIMEOUT/LATENCY fault trips it (becoming a
 * Resilience4j failure -> retry/compensate). Hosts are overridable by env.
 */
@Configuration
public class ClientsConfig {

    // Use the auto-configured RestClient.Builder (carries the tracing/observation
    // interceptors) so client calls create spans and propagate the W3C traceparent —
    // making the saga's downstream calls part of the same trace (docs/09 §1).

    @Bean
    public RestClient walletLedgerRestClient(RestClient.Builder builder,
                                             @Value("${clients.wallet-ledger.url:http://localhost:8081}") String baseUrl,
                                             ServiceTokenProvider tokens) {
        return builder
                .baseUrl(baseUrl)
                .requestInterceptor(bearerToken(tokens))
                .requestFactory(requestFactory(Duration.ofSeconds(2), Duration.ofSeconds(5)))
                .build();
    }

    @Bean
    public RestClient pspRestClient(RestClient.Builder builder,
                                    @Value("${clients.psp.url:http://localhost:8083}") String baseUrl,
                                    ServiceTokenProvider tokens) {
        return builder
                .baseUrl(baseUrl)
                .requestInterceptor(bearerToken(tokens))
                .requestFactory(requestFactory(Duration.ofSeconds(1), Duration.ofSeconds(2)))
                .build();
    }

    private static ClientHttpRequestInterceptor bearerToken(ServiceTokenProvider tokens) {
        return (request, body, execution) -> {
            request.getHeaders().setBearerAuth(tokens.getToken());
            return execution.execute(request, body);
        };
    }

    private static ClientHttpRequestFactory requestFactory(Duration connect, Duration read) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) connect.toMillis());
        factory.setReadTimeout((int) read.toMillis());
        return factory;
    }
}
