package com.digitalwallet.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Edge security (reactive). The gateway validates the JWT against the issuer's JWKS and
 * forwards it downstream, where each service re-validates and authorizes (defence in
 * depth, docs/08 §1). Business routes require an authenticated token; health/info and the
 * demo health-passthrough routes are open.
 *
 * <p>CORS is enabled here so the browser SPA (docs/15) can call the gateway from its own
 * dev origin. Origins are configurable ({@code WEB_ORIGINS}); the default allows any
 * localhost port for local development. In a same-origin deploy (SPA served behind the
 * gateway) CORS simply never triggers.
 */
@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http,
                                                         CorsConfigurationSource corsConfigurationSource) {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(exchange -> exchange
                        // Preflight requests must reach the CORS filter, not auth.
                        .pathMatchers(HttpMethod.OPTIONS).permitAll()
                        // The SPA shell + assets (served by this gateway) load before login.
                        .pathMatchers("/", "/index.html", "/config.js", "/favicon.ico",
                                "/js/**", "/css/**", "/assets/**", "/vendor/**").permitAll()
                        // Login/registration must be reachable without a token.
                        .pathMatchers("/auth/**").permitAll()
                        .pathMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus").permitAll()
                        // Everything else (the /api/v1/** business APIs) still requires a valid JWT.
                        .anyExchange().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${web.cors.allowed-origin-patterns:http://localhost:*,http://127.0.0.1:*}") List<String> origins) {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOriginPatterns(origins);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // The SPA sends Authorization, JSON bodies, an Idempotency-Key, and the PIN step-up
        // token (X-Txn-Authorization, P1 docs/18) on money mutations.
        cfg.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Txn-Authorization"));
        cfg.setExposedHeaders(List.of("X-Idempotency-Replayed", "X-Correlation-Id"));
        cfg.setAllowCredentials(true);
        cfg.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }
}
