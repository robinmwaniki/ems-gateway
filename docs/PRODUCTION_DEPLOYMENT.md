# EMS Gateway production deployment

The local Compose stack remains a development-only environment. It uses stub upstreams and a local-only shared HMAC secret. Never deploy that Compose stack unchanged.

The production Docker image starts with the `prod` Spring profile by default. It contains only the gateway application, runs as an unprivileged user, listens on port `9000`, and exposes a readiness health check at `/actuator/health/readiness`. Production configuration requires explicit upstream URLs and the shared backend HMAC signing key; it has no localhost or development credential fallbacks.

## Required environment

Set these values in the hosting provider's environment/secret manager:

| Variable | Required | Purpose |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | yes | Set to `prod` (the image default). |
| `GATEWAY_PORT` | no | Internal listen port; defaults to `9000`. |
| `EMS_API_URL` | yes | Reachable HTTPS origin for the Spring Boot EMS backend. |
| `FINANCE_URL` | yes | Reachable HTTPS origin for the Finance upstream if the `/finance/**` route is retained. |
| `FRONTEND_URL` | yes | Reachable HTTPS origin for the React frontend. |
| `JWT_SECRET` | yes | Same Base64 HMAC key used by the EMS backend; at least 32 decoded bytes. The gateway allows HS256 only. |
| `JWT_ISSUER` | no (`employee-management-system`) | Exact issuer required in backend-issued access tokens. |
| `JWT_AUDIENCE` | no (`ems-api`) | Required audience claim for gateway and backend validation. |
| `CORS_ALLOWED_ORIGINS` | yes | Comma-separated exact browser origins; no wildcard. |
| `SPRING_DATA_REDIS_HOST` / `SPRING_DATA_REDIS_PORT` | yes | Reachable Redis endpoint (default port `6379`). |
| `SPRING_DATA_REDIS_PASSWORD` | when required | Redis authentication secret; inject from the provider secret manager. |
| `SPRING_DATA_REDIS_SSL_ENABLED` | recommended | Set to `true` when connecting to managed Redis over TLS. |
| `GATEWAY_API_RATE_LIMIT_REPLENISH_RATE` | no | API tokens replenished per second; defaults to `10`. |
| `GATEWAY_API_RATE_LIMIT_BURST_CAPACITY` | no | API burst capacity; defaults to `20`. |
| `GATEWAY_FINANCE_RATE_LIMIT_REPLENISH_RATE` | no | Finance tokens replenished per second; defaults to `20`. |
| `GATEWAY_FINANCE_RATE_LIMIT_BURST_CAPACITY` | no | Finance burst capacity; defaults to `40`. |
| `EMS_API_MAX_CONCURRENT_REQUESTS` | no | Maximum active API upstream requests per gateway instance; defaults to `50`. |
| `FINANCE_MAX_CONCURRENT_REQUESTS` | no | Maximum active Finance upstream requests per gateway instance; defaults to `25`. |
| `EMS_API_MAX_REQUEST_BODY_BYTES` | no | Maximum streamed request body size for `/api/**`; defaults to 10 MiB. |
| `FINANCE_MAX_REQUEST_BODY_BYTES` | no | Maximum streamed request body size for `/finance/**`; defaults to 10 MiB. |
| `SERVER_FORWARD_HEADERS_STRATEGY` | no | Defaults to `none`. Set to `framework` only behind a trusted ingress that overwrites client-supplied forwarded headers. |
| `SENTRY_DSN` | no | Optional Sentry project DSN. Leave unset or empty to disable event delivery. |
| `SENTRY_ENVIRONMENT` | no | Sentry environment label; defaults to `local`. |
| `SENTRY_RELEASE` | no | Optional release identifier for grouping events by deployment. |
| `SENTRY_TRACES_SAMPLE_RATE` | no | Sentry trace sampling rate; defaults to `0.0` (error monitoring only). |

The gateway does not connect to PostgreSQL. Redis is required for distributed route rate limiting; provide a dedicated Redis instance reachable from every gateway replica. The gateway currently exports traces to an OTLP collector when configured. Logs are written to standard output; the platform should collect them.

The gateway validates backend-issued tokens with HS256, the exact `JWT_ISSUER`, the `JWT_AUDIENCE`, a non-empty subject and valid expiry/not-before timestamps. A missing, malformed or too-short `JWT_SECRET` prevents startup; invalid signature/issuer/audience/expiry/subject requests fail closed. The gateway forwards the original bearer token and the backend validates it again, reloads enabled-account state and current permissions from PostgreSQL, and enforces the domain permission rules. The gateway does not inject identity headers; it strips client-supplied `X-Authenticated-*`, `X-Auth-Request-*` and `X-Forwarded-User/Email/Roles` headers before protected upstream forwarding. Normal `X-Forwarded-For` handling remains separate transport metadata and must be trusted only through the backend's configured proxy CIDRs. Redis-backed rate limiting uses the authenticated principal name for API requests and the direct socket peer IP for requests without an authenticated principal; client-supplied `X-Forwarded-For` is not used as an identity. API and finance rate, concurrency and request-body limits are independently configurable. The gateway rejects declared oversized bodies before forwarding and counts streamed/chunked body bytes without buffering the complete payload; requests above the configured limit receive a standardized `413 REQUEST_TOO_LARGE` response. The default body limit is 10 MiB per API/Finance request and can be raised independently when legitimate document uploads require it. The route bulkhead uses non-blocking permit acquisition and immediately returns a standardized `503 UPSTREAM_CAPACITY_EXCEEDED` response when a route reaches its concurrency cap; it does not queue or block request threads. The `ems.gateway.bulkhead.active`, `ems.gateway.bulkhead.capacity`, and `ems.gateway.bulkhead.rejected` Micrometer metrics expose active requests, configured capacity and rejected requests by low-cardinality route ID. Limits apply per gateway instance; size them against the total number of replicas and upstream capacity. Redis errors fail closed (the gateway does not silently bypass quotas), so configure Redis availability, TLS, credentials, connection limits and backups/HA according to the hosting provider. The same HMAC secret is capable of signing as well as verifying tokens, so the gateway is part of the trusted token-signing boundary. Restrict secret access to the backend and gateway workloads; never expose it to React, logs or issue comments. Rotate it only in a coordinated backend/gateway release: update both secret stores, restart both components, invalidate old tokens and require users to authenticate again. The current validator does not support overlapping old/new keys.

## Container build and local run

```bash
docker build --tag ems-gateway:local .

docker run --rm --publish 9000:9000 \
  --env SPRING_PROFILES_ACTIVE=prod \
  --env EMS_API_URL=https://ems-api.example.com \
  --env FINANCE_URL=https://finance.example.com \
  --env FRONTEND_URL=https://ems.example.com \
  --env JWT_SECRET="$JWT_SECRET" \
  --env JWT_ISSUER=employee-management-system \
  --env JWT_AUDIENCE=ems-api \
  --env CORS_ALLOWED_ORIGINS=https://ems.example.com \
  ems-gateway:local
```

Use a secret manager or workload identity for credentials in real deployments; the example contains public endpoint values only. The gateway image is independent of Render and can run on any OCI-compatible container platform. Production deployments must provide Redis separately; do not expose Redis publicly.

## Platform deployment patterns

- **Render:** create a Docker web service from this repository, select the reviewed release branch, expose port `9000`, and set the required production variables in the service's environment settings. Do not use the local Compose file as the Render deployment definition.
- **AWS:** run the image on ECS/Fargate or EKS. Inject configuration through task definitions/Secrets Manager and use an ALB HTTPS listener with the readiness path.
- **Azure:** run on Container Apps or AKS. Use managed identity/Key Vault for secrets and configure the ingress health probe.
- **Google Cloud:** run on Cloud Run or GKE. Configure container port `9000`, Secret Manager references and the startup/readiness probes.
- **DigitalOcean:** use App Platform container deployment or DOKS; configure the health check and secret environment values.
- **Kubernetes:** set container port `9000`, readiness path `/actuator/health/readiness`, liveness path `/actuator/health/liveness`, resource requests/limits and Secret references. Terminate public TLS at the ingress.
- **Private Docker host:** run the same image behind a TLS reverse proxy; publish only the proxy publicly and keep the gateway on a private network.

No provider-specific application code is required. The backend, frontend and gateway may live on separate providers, provided the gateway has DNS and network access to the configured HTTPS upstream origins. If a service is private, connect networks using the provider's private networking, peering or VPN rather than assuming containers share a network.

## TLS, CORS and proxy trust

Terminate public HTTPS at the provider load balancer or ingress. Keep upstream service traffic on private networking or HTTPS. Configure CORS with the exact frontend origin(s), for example `https://ems.example.com`; do not use `*`. Credentials are not enabled by the gateway's CORS policy.

Forwarded headers are disabled by default. If the platform terminates TLS before the gateway and the application must honor the original scheme/host, set `SERVER_FORWARD_HEADERS_STRATEGY=framework` only when the ingress strips inbound client-supplied `Forwarded` and `X-Forwarded-*` headers and writes trusted values itself. Do not expose the gateway management endpoints through an unrestricted public route.

## Health, ports and resources

- Container port: `9000`.
- Liveness: `/actuator/health/liveness` (also `/livez` when additional probe paths are enabled).
- Readiness: `/actuator/health/readiness` (also `/readyz`).
- Docker health check: `/actuator/health/readiness`.
- Actuator exposes only health in the production profile; health details are hidden.

Readiness indicates that the gateway process has started and can accept traffic. It does not prove that every downstream service is available. Use the authenticated routing smoke test below to validate the backend network path.

Start with 0.5 vCPU and 512 MiB memory for a low-traffic deployment, then tune using CPU, heap, connection-pool, latency and request-concurrency metrics. The JVM uses `MaxRAMPercentage=75`; leave headroom for native Netty buffers and the operating system. Scale horizontally behind the provider load balancer; the gateway keeps no local state.

## Deployment smoke test

After deployment, set `GATEWAY_URL` to the public HTTPS origin and `ACCESS_TOKEN` to a short-lived test token issued by the production Keycloak realm with audience `ems-api` and a linked employee profile.

```bash
curl --fail --show-error "$GATEWAY_URL/actuator/health/readiness"

curl --fail --show-error \
  --header "Authorization: Bearer $ACCESS_TOKEN" \
  "$GATEWAY_URL/api/me/profile"
```

The second request must return the expected employee profile through the gateway. A 401/403 indicates token, issuer, audience or downstream authorization configuration; a connection/5xx error indicates DNS, TLS, network policy or upstream availability. Do not paste access tokens into logs or support tickets.

## Local development

The root `docker-compose.yml` remains local-only and explicitly selects the `local` profile. It starts version-pinned stub services, Redis with a persistent local volume, and a development Keycloak realm. The Maven test suite expects Redis on `localhost:6379`; start it with `docker compose up -d redis` before running `mvn verify` outside CI.

```bash
docker compose up --build
# Gateway: http://localhost:9000
# Keycloak: http://localhost:8180
docker compose down
```

To reset local Keycloak data, use `docker compose down -v`; this permanently deletes the local Keycloak database volume. Never run that command against production data.

## Release and compatibility

Build and test with Java 21:

```bash
# Start a local Redis instance first (or use the repository Compose Redis service).
docker compose up -d redis
./mvnw --batch-mode --no-transfer-progress verify
docker build --tag ems-gateway:ci .
```

Deploy the gateway and backend independently. Keep the `ems-api` audience contract and route paths compatible across releases. Promote the gateway only after the image build, tests, health probe and authenticated backend smoke test pass.


## Metrics and distributed tracing

The gateway registers Micrometer HTTP server and Spring Cloud Gateway route metrics. Prometheus scraping is exposed at `/actuator/prometheus` as a read-only endpoint and requires a valid Keycloak bearer token with the configured `ems-api` audience. Health probes remain public; other management endpoints are not exposed in production. Do not put bearer tokens in Prometheus configuration committed to Git.

Configure tracing with:
- `OTEL_TRACES_SAMPLER_PROBABILITY`: sampling probability from `0.0` to `1.0` (default `0.1`).
- `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT`: OTLP/HTTP traces endpoint (default local collector at `http://localhost:4318/v1/traces`).

Trace context uses Micrometer Tracing/OpenTelemetry and propagates W3C `traceparent` and `tracestate` headers. Keep sampling conservative in production and ensure the collector is reachable from the gateway. The gateway does not record authorization headers or request bodies as tracing attributes.

### Optional local Prometheus and Grafana

The monitoring services are opt-in and do not affect normal gateway startup. Create a local token file containing a short-lived Keycloak access token accepted by the gateway (audience `ems-api`), then start the profile:

```bash
mkdir -p .secrets
# Store a short-lived test access token in .secrets/prometheus-token.
# Do not commit this file.
chmod 600 .secrets/prometheus-token
export GRAFANA_ADMIN_PASSWORD='use-a-local-strong-password'
docker compose --profile monitoring up --build
```

Prometheus is available at `http://localhost:9090`; Grafana is at `http://localhost:3000`. Grafana provisions the Prometheus datasource and the EMS Gateway dashboard from `monitoring/grafana`. The Prometheus scrape config reads its bearer token from a mounted secret file. Rotate the token when it expires. For production, configure Prometheus with a dedicated short-lived service-account token and a platform secret mount; do not expose Prometheus or Grafana publicly without network controls and authentication.

Dashboard queries use the standard Micrometer HTTP server and Spring Cloud Gateway request metrics. Verify metric names against `/actuator/prometheus` when upgrading Spring Boot or Spring Cloud because instrumentation names can change between framework releases.


## Optional Sentry exception monitoring

Sentry is disabled when `SENTRY_DSN` is unset or empty; the gateway starts and serves requests normally without a Sentry project. When configured, the gateway reports selected server-side failures (upstream connection failures, timeouts, upstream 5xx responses and unexpected gateway exceptions). Expected client errors, authentication failures and oversized-request 413 responses are not reported as exceptions.

Configure `SENTRY_DSN` in the hosting provider's secret manager. Set `SENTRY_ENVIRONMENT` to the deployment environment (for example, `production`) and optionally set `SENTRY_RELEASE` to the deployed commit or release identifier. Error-only monitoring is the default; tracing sampling remains `0.0` unless deliberately enabled.

Privacy controls are enabled by default: `send-default-pii=false`, request-body capture is disabled, and a before-send callback removes the complete HTTP request and user context from every event. The gateway does not add bearer tokens, cookies, passwords, query strings, request bodies or employee identity to Sentry events. Do not enable request-data capture or add sensitive values to exception messages.

To verify a configured project, temporarily point a local gateway at an unavailable test upstream and make an authenticated request to that route. Confirm that one upstream availability event appears in the selected Sentry project, with the deployment environment and stack trace but without request/user context. Remove the test failure and DSN after verification. Never use a real employee request or production credentials for this test.
