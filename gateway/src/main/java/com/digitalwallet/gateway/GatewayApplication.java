package com.digitalwallet.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * API Gateway — the single ingress for the platform: static routing to the business
 * services, JWT validation at the edge (forwarding the token downstream), and
 * correlation-id injection. It owns no business data and no database — by design
 * (docs/01-architecture-and-boundaries.md §3.1). Redis-backed rate limiting is a
 * documented future addition (docs/07), not yet provisioned.
 */
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
