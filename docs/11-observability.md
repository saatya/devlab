# Lab 11: Observability

Branch: `feat/lab11-observability`. If you can't see it, you can't operate it.

## What's wired up

| Signal | Produced by | Collected by | Where you look |
|---|---|---|---|
| **Metrics** | Spring Boot Actuator + Micrometer (`/actuator/prometheus`), `prometheus_client` in Python (`/metrics/`) | Prometheus, configured by `ServiceMonitor` CRDs | Prometheus UI, Grafana |
| **Alerts** | `PrometheusRule` CRD (`k8s/apps/base/order/monitoring.yaml`) | Prometheus → Alertmanager | Alertmanager UI |
| **Logs** | JSON to stdout (ECS format in Java, custom JSON in Python), with request ids | the container runtime; `kubectl logs` | add Loki + Grafana as an exercise |
| **Traces** | OpenTelemetry agents **injected by the OTel Operator** (`Instrumentation` CRD + pod annotation) | OpenTelemetry Collector → Jaeger | Jaeger UI |

## Open the UIs

```bash
kubectl -n observability port-forward svc/kps-kube-prometheus-prometheus 9090:9090 &
kubectl -n observability port-forward svc/kps-grafana 3000:80 &
kubectl -n observability port-forward svc/jaeger 16686:16686 &
kubectl -n observability get secret kps-grafana -o jsonpath='{.data.admin-password}' | base64 -d; echo
```
Service names come from the Helm release name `kps`; if yours differ, `kubectl -n observability get svc`.

In Prometheus → Status → Targets, both apps must be **UP**. If not: the ServiceMonitor selector doesn't match the Service labels, the port *name* is wrong, or the NetworkPolicy blocks the `observability` namespace. All three are classic.

Traces need the pods to be (re)created **after** the `Instrumentation` exists: `kubectl -n orders-dev rollout restart deploy`. Then `kubectl -n orders-dev get pod <order pod> -o yaml | grep -i otel` shows what the operator injected.

## Generate traffic

```bash
kubectl -n orders-dev port-forward svc/order-service 8080:8080 &
for i in $(seq 1 200); do
  curl -s -o /dev/null -X POST localhost:8080/api/v1/orders -H 'content-type: application/json' \
    -H "Idempotency-Key: load-$i-$RANDOM" -d '{"customerId":"load","items":[{"sku":"APL-1","quantity":1}]}'
done
```
(Create product `APL-1` with plenty of stock first; once it runs out you'll see 409s, which is useful too.)

## PromQL you must be able to write

```promql
# Request rate per service (req/s)
sum by (application) (rate(http_server_requests_seconds_count[5m]))

# Error ratio of order-service (5xx / all)
sum(rate(http_server_requests_seconds_count{application="order-service",status=~"5.."}[5m]))
/ sum(rate(http_server_requests_seconds_count{application="order-service"}[5m]))

# p95 latency of inventory-service by route, from the histogram
histogram_quantile(0.95, sum by (le, route) (rate(http_server_request_duration_seconds_bucket[5m])))

# Business metric: reservation outcomes
sum by (result) (rate(inventory_reservations_total[5m]))

# JVM heap used vs max
sum by (pod) (jvm_memory_used_bytes{area="heap", application="order-service"})

# Pods restarting (from kube-state-metrics, installed by the stack)
increase(kube_pod_container_status_restarts_total{namespace="orders-dev"}[1h]) > 0
```

`rate()` only on counters. Averages hide pain; use percentiles (p95/p99) for latency. Never average percentiles across pods; aggregate the histogram buckets, then compute the quantile (as above).

## Methods to structure dashboards

- **RED** for services: **R**ate, **E**rrors, **D**uration.
- **USE** for resources: **U**tilization, **S**aturation, **E**rrors (CPU, memory, DB connections: `hikaricp_connections_pending` is saturation).
- **SLO**: e.g. "99.5% of order requests succeed and complete under 500 ms over 30 days". The **error budget** is the 0.5%. Alert on budget **burn rate**, not on every blip.

## Follow one request through everything

1. Place one order and note the time.
2. Jaeger: search service `order-service` → one trace shows `POST /api/v1/orders` → JDBC queries → HTTP call → `inventory-service` → its SQL. The trace context crossed languages through the W3C `traceparent` header that both agents propagate.
3. Logs: `kubectl -n orders-dev logs deploy/inventory-service --since=5m` and find the reservation by time and order id. (Exercise 6 makes this one grep instead of a search.)
4. Metrics: the request shows up in the rate/latency panels.

That is what "observability" means in an incident: metrics tell you *something* is wrong, traces tell you *where*, logs tell you *why*.

## Exercises
1. Build a Grafana dashboard with RED panels for both services and a reservation-outcomes panel. Export its JSON into `k8s/observability/dashboards/` and load it with a ConfigMap labelled `grafana_dashboard: "1"` (the kube-prometheus-stack Grafana sidecar picks those up).
2. Import a community **JVM Micrometer** dashboard from grafana.com (search for it; check that it uses the `application` label).
3. Trigger `OrderServiceHighErrorRate` on purpose (hibernate the inventory DB as in Lab 8 drill 3 and send traffic). Watch it go *pending* then *firing* in the Prometheus Alerts page.
4. Install Loki + Promtail (or Grafana Alloy) with Helm and query logs by `request_id` in Grafana.
5. Write an SLO burn-rate alert for order availability (multiwindow: 1h and 5m windows both above 14.4× burn).
6. **Correlation id across services**: in `HttpInventoryClient`, forward an `x-request-id` header (generate one per incoming request with a servlet filter that also puts it in the SLF4J MDC). inventory-service already reads, logs and echoes `x-request-id`. Now one `grep` finds the request in both services' logs.

## Explain it out loud
- Counter vs gauge vs histogram, with one example of each from this lab.
- Why is a label like `user_id` or raw URL path dangerous in Prometheus?
- How does a trace started in Java continue in Python?
