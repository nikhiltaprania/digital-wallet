package com.digitalwallet.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Phase 1 smoke test: the gateway application context wires up (routes parse,
 * filters register) with no external dependencies required. Real routing and
 * security tests arrive with their respective phases.
 */
@SpringBootTest
class GatewayApplicationTests {

    @Test
    void contextLoads() {
        // Context startup is the assertion. Fails the build if routes/filters misconfigure.
    }
}
