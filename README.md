# EMS Gateway

A Spring Cloud Gateway (WebFlux) edge service for routing browser and API traffic to the Employee Management System and configured upstream applications. It validates the EMS backend's HS256 bearer-token contract and centralizes CORS policy, request limits, rate limiting, resilience controls, correlation IDs and operational telemetry.

## Architecture

```mermaid
flowchart TD
    CLIENT[Browser / API client] -->|Login| EMS[EMS Spring Boot API / token issuer]
    EMS -->|HS256 access token| CLIENT
    CLIENT -->|Bearer token| GW[EMS Gateway :9000]
    GW -->|Original bearer token /api/**| EMS
    GW -->|/finance/** · configured FINANCE_URL| FIN[Configured Finance upstream]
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
| `/finance/**` | `FINANCE_URL` | Authenticated upstream traffic; strips the `/finance` prefix and applies independent resilience, rate and body-size limits. |
| `/**` | `FRONTEND_URL` | Frontend fallback route. |

The gateway does not store application or financial records. Downstream services remain authoritative for domain authorization and data access.

## Finance integration status

The `/finance/**` route is a configurable proxy route, not proof that the Student Finance Manager is currently an API-compatible upstream.

The Student Finance Manager is a Laravel application whose protected pages currently use Laravel session authentication. The gateway's Finance route requires an EMS-issued HS256 bearer token and forwards the request after stripping the `/finance` prefix. Those authentication and routing contracts are not interchangeable.

**Do not point `FINANCE_URL` at the current Student Finance Manager deployment and assume Finance API integration is complete.** A production integration needs an explicitly designed API boundary and compatible authentication (or a separately secured adapter). Until that exists, keep the Finance upstream unset or point it only at a service that implements the expected contract. Do not weaken the gateway's Finance authentication to make the session-based application appear compatible.

## Security boundary

- Validates backend-issued HS256 tokens using the `employee-management-system` issuer, `ems-api` audience, expiry and required subject.
- Maps the signed top-level `roles` and `permissions` claims for gateway identity/rate limiting; the backend independently reloads current permissions and account state from PostgreSQL.
- Forwards the original bearer token for backend revalidation. It strips client-supplied identity headers such as `X-Authenticated-User`, `X-Authenticated-Roles`, `X-Auth-Request-*` and `X-Forwarded-User` from protected upstream requests.
- Requires bearer authentication for `/api/**` and `/finance/**`; CORS preflight requests are permitted.
- Uses configured browser origins; credentials are not enabled in the gateway CORS policy.
- Does not trust client-supplied `X-Forwarded-For` as the rate-limit identity.
- Uses structured error responses with a correlation `X-Request-Id`.
- Keeps Sentry optional; request bodies and default PII are not attached by default.

Frontend route guards are not a security boundary. Downstream services must independently enforce authorization for every protected operation.

## Resilience and observability

- Resilience4j circuit breakers for EMS and Finance upstream routes.
- Non-blocking per-route concurrency bulkheads.
- Redis-backed route rate limiting with principal-based keys for authenticated traffic.
- Bounded request-body streaming and configured upstream connection/response timeouts.
- Micrometer metrics, Prometheus endpoint, OTLP trace export and optional Sentry error reporting.
- Production Actuator exposure is restricted; follow the deployment guide before publishing management endpoints.

## Local development

The Compose stack is a development-only environment. It uses stub upstreams and a local-only shared HMAC secret; never deploy it unchanged.

```bash
docker compose up --build -d
./mvnw clean verify
docker compose down
```

The local gateway listens on [http://localhost:9000](http://localhost:9000). Generate a Base64 key with `openssl rand -base64 48` and export it as `JWT_SECRET`; use the same value in the backend and gateway. The issuer and audience default to `employee-management-system` and `ems-api`. Redis is required for the rate-limiter path. The optional monitoring profile can be started separately:

```bash
docker compose --profile monitoring up --build -d
```

## Production deployment

Use the production container profile and configure upstreams, the shared backend `JWT_SECRET`, issuer/audience, CORS and Redis values through the hosting provider's environment/secret manager. Rotate the shared HMAC key only through a coordinated backend/gateway release.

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
