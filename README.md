# DevLab: from zero to job-ready backend engineer

A hands-on lab that teaches **core Java, Spring Boot, Python, FastAPI, Pydantic, pandas, SQL databases, Git/PR/code review, Docker, Kubernetes (including CRDs and operators), Jenkins CI/CD and observability** by building and shipping one realistic system.

You will build, test, review, deploy and operate this:

```
                  ┌───────────────────────── Kubernetes namespace: orders-dev ─────────────────────────┐
  client ──HTTP──▶│ order-service (Java 21, Spring Boot 4)  ──HTTP──▶  inventory-service (Python, FastAPI) │
                  │   │ JPA + Flyway                                     │ SQLAlchemy + Alembic + pandas    │
                  │   ▼                                                  ▼                                  │
                  │ orders-db (PostgreSQL)                          inventory-db (PostgreSQL)              │
                  │   both databases created and run by the CloudNativePG OPERATOR (CRD "Cluster")        │
                  └──────────────────────────────────────────────────────────────────────────────────────┘
   GitHub PR ──▶ Jenkins (build pods run as ServiceAccount jenkins-deployer, no stored credentials)
                 test ▶ build image (rootless BuildKit) ▶ push ▶ migrate DB ▶ deploy ▶ smoke test ▶ auto-rollback
   Observability: Prometheus Operator (ServiceMonitor, PrometheusRule) + Grafana, OpenTelemetry Operator + Jaeger
```

**The business story.** A customer places an order. `order-service` asks `inventory-service` to reserve stock (all items or none), stores the order, and gives the stock back if anything fails or the order is cancelled. Every request is **idempotent**: a client retrying after a network blip never double-reserves or double-charges. `inventory-service` also produces pandas reports (sales by SKU, low stock) through an API and a nightly CronJob.

These are the problems real backend teams solve every day: input validation, transactions, concurrency, remote calls with timeouts, compensation, migrations, rolling deploys, least privilege, and being able to see what production is doing.

---

## How to use this lab

1. Do the labs **in order**. Each one builds on the last.
2. **Every lab is done on a Git branch and merged through a Pull Request** (Lab 1 sets this up). That is how you get fluent with commits, PRs and code reviews: by doing ~40 of them.
3. Type the commands yourself. When a step says *"predict first"*, write your prediction down before running it.
4. Each lab ends with **exercises** and **"explain it out loud"** questions. If you can't explain it, redo the section.

| # | Lab | You will learn | Time |
|---|-----|----------------|------|
| 0 | [Setup](docs/00-setup.md) | Install and verify every tool | 2h |
| 1 | [Git, PRs, code review](docs/01-git-workflow.md) | Branches, commits, PRs, reviews, conflicts, rebase | 4h |
| 2 | [Core Java](docs/02-java-core.md) | 7 runnable lessons: OOP, collections, streams, generics, exceptions, concurrency, patterns | 12h |
| 3 | [Core Python, pandas, Pydantic](docs/03-python-core.md) | 5 runnable lessons | 10h |
| 4 | [Databases & SQL](docs/04-databases.md) | SQL, joins, indexes, EXPLAIN, transactions, locking, migrations | 6h |
| 5 | [FastAPI inventory-service](docs/05-fastapi-inventory-service.md) | Layers, DI, validation, idempotency, row locks, tests | 8h |
| 6 | [Spring Boot order-service](docs/06-spring-boot-order-service.md) | Beans, JPA, transactions, RestClient, ProblemDetail, testing pyramid | 10h |
| 7 | [Containers](docs/07-containers.md) | Multi-stage Dockerfiles, non-root, compose | 3h |
| 8 | [Kubernetes](docs/08-kubernetes.md) | Every core kind, probes, RBAC, NetworkPolicy, HPA, PDB, break-and-fix drills | 10h |
| 9 | [CRDs & Operators](docs/09-crds-and-operators.md) | Use 3 operators, then write your own | 5h |
| 10 | [Jenkins CI/CD](docs/10-jenkins-cicd.md) | Pipeline as code, non-human deploy identity, rollback | 6h |
| 11 | [Observability](docs/11-observability.md) | Metrics, logs, traces, PromQL, alerts, SLOs | 5h |
| 12 | [Capstone & job readiness](docs/12-capstone-and-job-readiness.md) | Ship a feature end-to-end; interview prep | 10h+ |

Roughly 90 focused hours. At 2 hours a day that is about 6–7 weeks; the capstone is where it sticks.

## Repository map

```
java-core/            7 single-file Java lessons (java LessonXX.java), each self-checking
python-core/          5 single-file Python lessons, each self-checking
inventory-service/    FastAPI + Pydantic + SQLAlchemy + Alembic + pandas, pytest suite
order-service/        Spring Boot 4 + JPA + Flyway + RestClient, JUnit 5 / Mockito / MockMvc / Testcontainers
operator/             Your own Kubernetes operator (CRD FeatureFlagSet + kopf controller)
k8s/platform/         Namespaces, deploy identity (RBAC), quotas, PostgreSQL clusters (CRDs)
k8s/apps/             Kustomize base + dev overlay for both services; jobs/ = migration + smoke test
k8s/observability/    OpenTelemetry Collector + Instrumentation CRDs, Jaeger
k8s/examples/         StatefulSet, DaemonSet, Gateway API HTTPRoute (reference)
jenkins/              Helm values + build pod definition
Jenkinsfile           The CI/CD pipeline
scripts/              kind cluster + local registry, platform install, offline manifest validator
docs/                 The lab guide (start at docs/00-setup.md)
```

## What was verified when this lab was built (read this: no hidden surprises)

I tested what could be tested in the build environment, and I'm telling you exactly what could not be:

| Part | Status |
|------|--------|
| `python-core/` 5 lessons | **Run, all checks pass** (Python 3.13, pandas 3.1.2, Pydantic 2.14) |
| `java-core/` 7 lessons | **Run, all checks pass** (OpenJDK 21) |
| `inventory-service` | **16 tests pass**, lint clean. Concurrency test **run against real PostgreSQL 16**: 20 buyers, 10 items, exactly 10 succeed. With the row lock removed, the same test fails (20 succeed = overselling), which proves the test catches the bug. Alembic migration applied and checked against both SQLite and PostgreSQL. |
| `order-service` | **Not compiled here.** The build machine could not reach Maven Central. The code uses Spring Boot 4.1 APIs that I checked against the official migration guide and docs (renamed starters, new test-annotation packages, Testcontainers 2.x coordinates). **Your first task in Lab 6 is `mvn verify`.** If something fails to compile, fixing it is a realistic exercise; the error message will name the exact line. The SQL migration was run against PostgreSQL. |
| `operator/` | Unit tests pass. kopf CLI flags verified. Not run against a live cluster here. |
| Kubernetes YAML, Jenkinsfile | YAML parsed, the dev overlay rendered and checked by `scripts/validate_manifests.py`. Every shell block in the Jenkinsfile was syntax-checked after simulating Groovy's escaping. **Not applied to a live cluster here** (no Docker daemon available). Lab 8 starts with a server-side dry run that catches anything the offline check can't. |
| Tool versions | Checked on 2026-12-12. Third-party images marked `LAB:` in comments use moving tags; pin them as an exercise. |

If you hit a problem, it is almost always one of: a newer chart/image changed a default, your machine has too little memory (give Docker **at least 8 GB, ideally 12 GB**), or a typo. The troubleshooting sections in each lab cover the common ones.
