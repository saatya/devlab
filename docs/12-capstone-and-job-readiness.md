# Lab 12: Capstone and job readiness

## Capstone: ship a real feature end-to-end, alone, through the full process

**Feature: order shipping with stock confirmation.**

1. Inventory: `POST /api/v1/reservations/{id}/confirm` turns a RESERVED reservation into CONFIRMED (stock permanently gone). Confirmed reservations can't be released. Alembic migration if you add columns. Tests, including idempotency.
2. Order: `POST /api/v1/orders/{id}/ship` → calls confirm → moves the order to SHIPPED. Failure modes mapped correctly (inventory down → 503, already released → 409). Unit, slice and integration tests.
3. A new metric `orders_shipped_total` and a Grafana panel.
4. An alert if shipping errors exceed 2% for 10 minutes (`PrometheusRule`).
5. A feature flag `ship-enabled` delivered by **your operator** (Lab 9); order-service returns 404 for `/ship` when off.
6. Delivered as **3–5 small PRs**, each reviewed (self-review with the checklist in Lab 1, or ask a friend), each deployed by Jenkins, the last one verified with a trace in Jaeger.
7. Write `docs/adr/0001-shipping.md`, an **Architecture Decision Record**: context, decision, alternatives considered, consequences. Writing ADRs is a senior habit that interviewers notice.

When you can do this without looking at the solutions in the earlier labs, you are ready to contribute on a real team.

## Interview question bank (answer each out loud in under 2 minutes)

**Java**
- `equals`/`hashCode` contract and what breaks without it. `HashMap` internals in one minute.
- Checked vs unchecked exceptions; when you'd create a custom exception.
- Streams: `map` vs `flatMap`; `groupingBy` example; are streams always faster than loops? (No.)
- Virtual threads: what they solve, what they don't (CPU-bound work; pinning around `synchronized` blocks in older JDKs).
- Immutability and records; sealed interfaces with pattern matching.

**Spring Boot**
- Dependency injection and bean lifecycle. Constructor vs field injection.
- How auto-configuration decides what to create.
- `@Transactional`: propagation basics, self-invocation pitfall, why not to wrap remote calls.
- JPA: lazy vs eager, N+1, optimistic locking with `@Version`, why `ddl-auto=update` is banned in prod.
- Testing: `@WebMvcTest` vs `@SpringBootTest`, Mockito, Testcontainers.

**Python / FastAPI / Pydantic / pandas**
- `async def` vs `def` endpoints, and what blocks the event loop.
- Dependencies with `yield`. Pydantic v2 validators. Settings from env.
- pandas: `groupby/agg`, `merge` types, Copy-on-Write in pandas 3, vectorization vs `apply`.

**Databases**
- Index design for a given query; reading `EXPLAIN ANALYZE`.
- Isolation levels and the lost update; pessimistic vs optimistic locking; deadlock prevention.
- Zero-downtime migrations (expand/contract).

**Distributed systems**
- Idempotency keys. Timeouts, retries with backoff + jitter, circuit breakers. Why retries need idempotency.
- Saga vs 2PC; the outbox pattern.
- What happens when a dependency is slow vs down?

**Kubernetes / CI/CD / Observability**
- Deployment vs StatefulSet vs DaemonSet; rolling update mechanics; probes.
- Requests vs limits; OOMKilled; HPA.
- RBAC and ServiceAccounts; how your pipeline deploys without stored credentials.
- CRDs and operators; reconcile loop.
- RED/USE, histograms and percentiles, SLOs and error budgets, tracing across services.

**Behavioural (use STAR: Situation, Task, Action, Result)**
- "Tell me about a bug you found." Use the overselling test from Lab 5: you can demonstrate the bug AND the fix.
- "Tell me about a design trade-off." No transaction around the remote call; compensation instead.

## Honest gaps: what this lab does NOT cover (learn next, in this order)

1. **Security in depth**: OAuth2/OIDC and JWT validation (Spring Security resource server; FastAPI dependencies), OWASP Top 10, secrets managers + External Secrets Operator.
2. **Messaging**: Kafka basics, at-least-once delivery, consumer idempotency, the outbox pattern.
3. **A cloud provider** for real: one of AWS/GCP/Azure: managed Kubernetes, managed Postgres, IAM / workload identity.
4. **Infrastructure as code**: Terraform (or OpenTofu) for the cluster and databases.
5. **GitOps**: Argo CD or Flux.
6. **Performance testing**: k6 or Gatling against the order flow, reading the results with your dashboards.
7. **System design** practice: rate limiter, URL shortener, payments ledger.

## A sustainable plan after the lab

- Weekly: one small PR to an open-source project you used here (docs fixes count).
- Keep this repo public (after removing anything personal) as your portfolio: the PR history, ADRs, and the passing pipeline are evidence of how you work.
- Re-implement one service in the other language (inventory in Spring Boot, or order in FastAPI). Nothing deepens understanding faster.
