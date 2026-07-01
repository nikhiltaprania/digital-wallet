package com.digitalwallet.gateway;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Ensures every request carries a correlation id (docs/09 §3). Implemented as a
 * {@link WebFilter} at HIGHEST_PRECEDENCE so it runs BEFORE Spring Security wraps the
 * exchange — at that point the request/response headers are still mutable. (A Spring
 * Cloud Gateway {@code GlobalFilter} runs after the security chain, where the headers
 * are read-only and mutation throws.) The id is propagated downstream and echoed back.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdWebFilter implements WebFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String existing = exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER);
        String id = StringUtils.hasText(existing) ? existing : UUID.randomUUID().toString();

        exchange.getResponse().getHeaders().set(CORRELATION_ID_HEADER, id);

        ServerWebExchange mutated = exchange.mutate()
                .request(builder -> builder.headers(headers -> headers.set(CORRELATION_ID_HEADER, id)))
                .build();
        return chain.filter(mutated);
    }
}
