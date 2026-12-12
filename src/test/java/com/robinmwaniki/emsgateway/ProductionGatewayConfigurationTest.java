package com.robinmwaniki.emsgateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("prod")
@TestPropertySource(properties = {
        "KEYCLOAK_ISSUER_URI=https://identity.example.test/realms/ems",
        "KEYCLOAK_JWK_SET_URI=https://identity.example.test/realms/ems/protocol/openid-connect/certs",
        "EMS_API_URL=https://api.example.test",
        "FINANCE_URL=https://finance.example.test",
        "FRONTEND_URL=https://app.example.test",
        "CORS_ALLOWED_ORIGINS=https://app.example.test"
})
class ProductionGatewayConfigurationTest {

    @Autowired
    private RouteLocator routeLocator;

    @Test
    void productionProfileUsesExplicitIndependentUpstreamOrigins() {
        Map<String, String> upstreams = routeLocator.getRoutes()
                .collectMap(Route::getId, route -> route.getUri().toString())
                .block();

        assertThat(upstreams)
                .containsEntry("ems-api", "https://api.example.test:443")
                .containsEntry("finance", "https://finance.example.test:443")
                .containsEntry("frontend", "https://app.example.test:443");
    }
}
