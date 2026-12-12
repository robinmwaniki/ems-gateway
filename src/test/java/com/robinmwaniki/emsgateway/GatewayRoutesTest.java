package com.robinmwaniki.emsgateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.cloud.gateway.route.RouteLocator;

/**
 * Loads the full application and checks that the routes in application.yml
 * were picked up. This also catches a wrong property name after a Spring
 * Cloud upgrade, because the routes would silently be missing.
 */
@SpringBootTest
class GatewayRoutesTest {

    @Autowired
    private RouteLocator routeLocator;

    @Autowired
    private RouteDefinitionLocator routeDefinitionLocator;

    private List<Route> routes() {
        return routeLocator.getRoutes().collectList().block();
    }

    @Test
    void loadsAllConfiguredRoutes() {
        List<String> ids = routes().stream().map(Route::getId).toList();

        assertThat(ids).containsExactlyInAnyOrder("ems-api", "finance", "frontend");
    }

    @Test
    void protectsApiAndFinanceRoutesWithIndependentCircuitBreakers() {
        RouteDefinition api = routeDefinitions().stream()
                .filter(route -> route.getId().equals("ems-api"))
                .findFirst()
                .orElseThrow();
        RouteDefinition finance = routeDefinitions().stream()
                .filter(route -> route.getId().equals("finance"))
                .findFirst()
                .orElseThrow();

        assertThat(api.getFilters())
                .anySatisfy(filter -> {
                    assertThat(filter.getName()).isEqualTo("CircuitBreaker");
                    assertThat(filter.getArgs().get("name")).isEqualTo("emsApiCircuitBreaker");
                });
        assertThat(finance.getFilters())
                .anySatisfy(filter -> {
                    assertThat(filter.getName()).isEqualTo("CircuitBreaker");
                    assertThat(filter.getArgs().get("name")).isEqualTo("financeCircuitBreaker");
                });
    }

    @Test
    void apiRouteMatchesOnlyApiPrefixAndPreservesItsPath() {
        RouteDefinition api = routeDefinitions().stream()
                .filter(route -> route.getId().equals("ems-api"))
                .findFirst()
                .orElseThrow();

        assertThat(api.getPredicates())
                .anySatisfy(predicate -> assertThat(predicate.getArgs().values())
                        .contains("/api/**"));
        assertThat(api.getFilters()).noneMatch(filter -> filter.getName().equals("StripPrefix"));
    }

    @Test
    void financeRouteStripsExactlyOnePrefixSegment() {
        RouteDefinition finance = routeDefinitions().stream()
                .filter(route -> route.getId().equals("finance"))
                .findFirst()
                .orElseThrow();

        assertThat(finance.getPredicates())
                .anySatisfy(predicate -> assertThat(predicate.getArgs().values())
                        .contains("/finance/**"));
        assertThat(finance.getFilters())
                .filteredOn(filter -> filter.getName().equals("StripPrefix"))
                .singleElement()
                .satisfies(filter -> assertThat(filter.getArgs().get("_genkey_0")).isEqualTo("1"));
    }

    private List<RouteDefinition> routeDefinitions() {
        return routeDefinitionLocator.getRouteDefinitions().collectList().block();
    }

    @Test
    void checksTheCatchAllFrontendRouteLast() {
        List<Route> routes = routes();
        int frontendOrder = routes.stream()
                .filter(route -> route.getId().equals("frontend"))
                .findFirst()
                .orElseThrow()
                .getOrder();

        assertThat(routes.stream()
                .filter(route -> !route.getId().equals("frontend"))
                .map(Route::getOrder))
                .allMatch(order -> order < frontendOrder);
    }
}