# Lab 7: Containers

Branch: `feat/lab7-containers`.

A **container image** is a read-only, layered filesystem + a start command. A **container** is a running process using that filesystem, isolated by Linux namespaces and limited by cgroups. It is NOT a VM: no separate kernel.

## Read both Dockerfiles first

`inventory-service/Dockerfile` and `order-service/Dockerfile` use the same ideas:

| Technique | Why |
|---|---|
| **Multi-stage build** | compilers, Maven, pip caches stay in the build stage; the final image only has the runtime. Smaller image, fewer CVEs. |
| **Copy dependency manifest first, source later** | `pom.xml` / `requirements.txt` change rarely, so the slow "download dependencies" layer is cached across builds. |
| **Non-root user with numeric UID (10001)** | if the app is compromised, the attacker isn't root; Kubernetes `runAsNonRoot` can verify a numeric UID. |
| **JRE, not JDK, at runtime** | no compiler in production. |
| **`-XX:MaxRAMPercentage=75`** | the JVM sizes its heap from the container's memory **limit**, leaving 25% for threads, metaspace, buffers. |
| **Spring Boot `jarmode=tools extract`** | splits libraries from your code: faster startup and better layer caching. |
| **`.dockerignore`** | keeps `.venv`, `target/`, tests and secrets out of the build context. |
| **Exec-form `CMD [...]`** | your process is PID 1 and receives SIGTERM directly (shell form would swallow it and break graceful shutdown). |

## Build and run

```bash
docker build -t inventory-service:local inventory-service
docker build -t order-service:local order-service      # first build downloads Maven deps: slow, then cached
docker images | grep -E "inventory|order"              # compare sizes

docker run --rm -p 8000:8000 inventory-service:local   # SQLite default: works stand-alone
curl -s localhost:8000/livez
```

Inspect what you built:
```bash
docker history inventory-service:local     # each layer and its size
docker run --rm inventory-service:local id # uid=10001: not root
docker run --rm --entrypoint sh inventory-service:local -c 'which gcc || echo "no compiler: good"'
```

## Exercises
1. Change one line in `app/main.py` and rebuild. Which layers were rebuilt? Now change `requirements.txt`. Explain the difference.
2. Add a `HEALTHCHECK` to the inventory Dockerfile. Then explain why Kubernetes **ignores** it (Kubernetes uses its own probes).
3. Scan both images with Trivy (`brew install trivy`; `trivy image inventory-service:local`). Pick one finding and decide: fix, accept, or not applicable. Write your reasoning in the PR.
4. Pin every base image to a digest (`python:3.13-slim@sha256:...`). What do you gain, and what new chore do you create? (Answer: reproducibility vs. you now must bump digests for security patches, which is what Renovate/Dependabot automate.)

## Explain it out loud
- Image vs container vs pod.
- Why does the order of `COPY` lines matter?
- What happens to an app that ignores SIGTERM when Kubernetes stops it? (It gets SIGKILL after `terminationGracePeriodSeconds`; in-flight requests are cut.)
