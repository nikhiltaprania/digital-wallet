package com.digitalwallet.reconciliation.config;

import com.digitalwallet.reconciliation.client.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Read-only clients to the three reconciliation sources. Each carries a SERVICE bearer
 * token and uses the auto-configured (tracing-instrumented) builder.
 */
@Configuration
public class ClientsConfig {

    @Bean
    public RestClient orchestrationRestClient(RestClient.Builder builder,
                                              @Value("${clients.orchestration.url:http://localhost:8082}") String url,
                                              ServiceTokenProvider tokens) {
        return builder.baseUrl(url).requestInterceptor(bearer(tokens)).requestFactory(http11()).build();
    }

    @Bean
    public RestClient pspRestClient(RestClient.Builder builder,
                                    @Value("${clients.psp.url:http://localhost:8083}") String url,
                                    ServiceTokenProvider tokens) {
        return builder.baseUrl(url).requestInterceptor(bearer(tokens)).requestFactory(http11()).build();
    }

    @Bean
    public RestClient ledgerRestClient(RestClient.Builder builder,
                                       @Value("${clients.ledger.url:http://localhost:8081}") String url,
                                       ServiceTokenProvider tokens) {
        return builder.baseUrl(url).requestInterceptor(bearer(tokens)).requestFactory(http11()).build();
    }

    // Explicit HTTP/1.1 transport (don't depend on classpath auto-detection / HTTP/2).
    private static ClientHttpRequestFactory http11() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(5000);
        return factory;
    }

    private static ClientHttpRequestInterceptor bearer(ServiceTokenProvider tokens) {
        return (request, body, execution) -> {
            request.getHeaders().setBearerAuth(tokens.getToken());
            return execution.execute(request, body);
        };
    }
}
