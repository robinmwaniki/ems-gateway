# Gateway integration and performance smoke tests

## CI test strategy

The normal CI suite is intentionally deterministic and does not depend on live
Keycloak, EMS API, or production infrastructure. Gateway proxy
integration tests use loopback stub upstreams. JWT validation tests use a local
ephemeral JWKS endpoint and a generated RSA test key. Redis is provided by the
CI service because rate limiting is part of the gateway request path.

## Bounded-concurrency smoke test

`ConcurrencyBulkheadGatewayFilterFactoryTest.keepsConcurrencyBoundedDuringAOneHundredRequestBurst`
is the repeatable performance-safety smoke test.

| Measure | Test threshold |
| --- | ---: |
| Concurrent request capacity | 4 |
| Requests submitted in one burst | 100 |
| Maximum admitted/active requests | 4 |
| Expected immediate capacity rejections | 96 |
| Active permits after cancelling admitted requests | 0 |

The test asserts the active gauge never exceeds the configured semaphore
capacity, excess requests receive HTTP 503, the rejection counter records all
rejected requests, and cancellation releases every acquired permit. A companion
test verifies that an upstream error also releases its permit.

These are resource-bound and lifecycle invariants, not a wall-clock latency
SLO. CI runners are shared and variable, so a hard millisecond threshold in the
ordinary test suite would be flaky and could hide regressions through retries.
Latency/throughput SLOs should be measured in a dedicated, controlled load-test
environment with a fixed runner, representative upstream latency, and a
versioned workload profile.

## Production route capacities

The active API route capacity is configurable:

- `EMS_API_MAX_CONCURRENT_REQUESTS` (default 50)

The `/finance/**` path is denied and has no upstream route until the Finance application's authentication contract is compatible with the gateway.

These limits apply per gateway instance. Capacity planning for multiple
instances must account for aggregate upstream concurrency across all instances.
