package com.digitalwallet.auth.service;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory SERVICE principals (client-credentials grant). Human users live in the persisted
 * store ({@link UserService}) as of R1; service clients are machine identities and stay
 * in-memory. Demo-only secrets — never real.
 */
@Component
public class DemoIdentities {

    public record ServiceClient(String clientId, String clientSecret, List<String> roles) {
    }

    private final Map<String, ServiceClient> clients = Map.of(
            "orchestration-service", new ServiceClient("orchestration-service",
                    "orchestration-secret", List.of("ROLE_SERVICE")),
            "reconciliation-service", new ServiceClient("reconciliation-service",
                    "reconciliation-secret", List.of("ROLE_SERVICE")));

    public Optional<ServiceClient> authenticateClient(String clientId, String clientSecret) {
        ServiceClient client = clients.get(clientId);
        return (client != null && client.clientSecret().equals(clientSecret))
                ? Optional.of(client) : Optional.empty();
    }
}
