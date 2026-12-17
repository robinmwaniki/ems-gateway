# EMS Gateway

A Spring Cloud Gateway (WebFlux) edge service for routing browser and API traffic to the Employee Management System and configured upstream applications. It centralizes Keycloak JWT validation, CORS policy, request limits, rate limiting, resilience controls, correlation IDs and operational telemetry.

## Architecture

```mermaid
flowchart TD
    CLIENT[Browser / API client] --> GW[EMS Gateway :9000]
    KC[Keycloak issuer + JWKS] -->|JWT validation| GW
    GW -->|/api/** · configured EMS_API_URL| EMS[EMS Spring Boot API]
    GW -->|/** · configured FRONTEND_URL| UI[React frontend]
    GW --> REDIS[(Redis rate-limit state)]
    GW --> METRICS[Prometheus / Actuator]
    GW --> TRACE[OTLP tracing]
    GW --> SENTRY[Optional Sentry reporting]
```

The upstream routes use explicitly configured origins. Eureka-based service discovery and multi-instance load balancing are not enabled; circuit breakers and bulkheads do not provide service discovery.

## Routes

| Gateway path | Upstream | Behavior |
| --- | --- | --- |
| `/api/**` | `EMS_API_URL` | Authenticated EMS API traffic, circuit breaker, concurrency bulkhead, Redis rate limiter and request-size limit. |
| `/**` | `FRONTEND_URL` | Frontend fallback route. |

The gateway does not store application or financial records. Downstream services remain authoritative for domain authorization and data access.

## Finance integration status

The `/finance/**` path is deliberately blocked at the gateway. The current Student Finance Manager is a Laravel application using session authentication; it does not implement the gateway's Keycloak bearer-token API contract. Requests to `/finance/**` are denied even when a valid EMS Keycloak token is supplied. Do not add a Finance upstream until a separately designed, tested API authentication contract exists.

## Security boundary

- Validates Keycloak access tokens using the configured issuer, JWK set and the `ems-api` audience.
- Converts configured Keycloak roles to Spring Security authorities.
- Requires bearer authentication for `/api/**`; explicitly denies `/finance/**` until a compatible API authentication contract is implemented.
- Uses configured browser origins; credentials are not enabled in the gateway CORS policy.
- Does not trust client-supplied `X-Forwarded-For` as the rate-limit identity.
- Uses structured error responses with a correlation `X-Request-Id`.
- Keeps Sentry optional; request bodies and default PII are not attached by default.

Frontend route guards are not a security boundary. Downstream services must independently enforce authorization for every protected operation.

## Resilience and observability

- Resilience4j circuit breaker for the EMS API upstream.
- Non-blocking per-route concurrency bulkheads.
- Redis-backed route rate limiting with principal-based keys for authenticated traffic.
- Bounded request-body streaming and configured upstream connection/response timeouts.
- Micrometer metrics, Prometheus endpoint, OTLP trace export and optional Sentry error reporting.
- Production Actuator exposure is restricted; follow the deployment guide before publishing management endpoints.

## Local development

The Compose stack is a development-only environment. It uses stub upstreams, a development Keycloak realm and local defaults; never deploy it unchanged.

```bash
docker compose up --build -d
./mvnw clean verify
docker compose down
```

The local gateway listens on [http://localhost:9000](http://localhost:9000). Keycloak is exposed on port 8180. Redis is required for the rate-limiter path. The optional monitoring profile can be started separately:

```bash
docker compose --profile monitoring up --build -d
```

## Production deployment

Use the production container profile and configure upstream, Keycloak, CORS and Redis values through the hosting provider's environment/secret manager.

See:
- [Production deployment and required environment](docs/PRODUCTION_DEPLOYMENT.md)
- [Gateway integration and performance smoke tests](docs/GATEWAY_TESTING.md)
- [Standard gateway error contract](docs/gateway-error-contract.md)

## Quality checks

```bash
./mvnw clean verify
```

The test suite uses local stub upstreams and a Redis service for deterministic gateway integration coverage. It does not require live EMS, Finance or Keycloak production services.

## Related repositories

- [EMS backend](https://github.com/robinmwaniki/employment-management-system)
- [EMS frontend](https://github.com/robinmwaniki/ems_frontend)
- [Student Finance Manager](https://github.com/robinmwaniki/Student-finance-manager)
