# Lab 9: CRDs and Operators

Branch: `feat/lab9-operator`.

## Concepts

- A **CRD** (CustomResourceDefinition) adds a new *kind* to the Kubernetes API: storage, schema validation, RBAC, `kubectl get`, watch. Nothing happens on its own.
- An **operator** is a controller that watches that kind and reconciles reality to match it, encoding the knowledge of a human operator (failover, backups, upgrades) in code.
- **Custom resource (CR)**: an instance of the new kind, e.g. one `Cluster` named `inventory-db`.

## Part A: use three operators you already installed

| Operator | CRDs you used | What it does for you |
|---|---|---|
| CloudNativePG | `Cluster` | Postgres pods, PVCs, TLS, replication, failover, **generated credentials Secret**, services `-rw/-ro/-r` |
| Prometheus Operator | `ServiceMonitor`, `PrometheusRule` (plus `Prometheus`, `Alertmanager` created by Helm) | turns "scrape my service" / "alert when..." objects into Prometheus config |
| OpenTelemetry Operator | `OpenTelemetryCollector`, `Instrumentation` | runs collectors; injects tracing agents into annotated pods |

Explore each:
```bash
kubectl get crds | grep -E "cnpg|monitoring.coreos|opentelemetry"
kubectl explain cluster.spec --api-version=postgresql.cnpg.io/v1 | head -40
kubectl -n orders-dev get cluster inventory-db -o jsonpath='{.status.phase}{"\n"}'   # operator-written status
kubectl -n orders-dev describe cluster inventory-db | tail -30                     # status + events
kubectl -n orders-dev get pods -l cnpg.io/cluster=inventory-db --show-labels
```

**Watch reconciliation happen**: delete the database primary pod and watch the operator recreate it (with 1 instance it restarts it; with `instances: 2` it would promote the replica: try it).
```bash
kubectl -n orders-dev delete pod inventory-db-1
kubectl -n orders-dev get pods -w
```

**Operator-generated secret**: `kubectl -n orders-dev get secret inventory-db-app -o jsonpath='{.data.uri}' | base64 -d`. Nobody wrote that password. Note that *you* can read it because you're cluster-admin in kind; the Jenkins identity can't (Lab 8 drill 8).

## Part B: write your own operator

`operator/` contains a complete one: **FeatureFlagSet** → ConfigMap.

```yaml
apiVersion: devlab.io/v1
kind: FeatureFlagSet
metadata: { name: checkout, namespace: orders-dev }
spec:
  targetConfigMap: checkout-flags
  flags: { new-checkout: true, express-shipping: false }
```
becomes a ConfigMap `checkout-flags` with `FLAG_NEW_CHECKOUT=true`, `FLAG_EXPRESS_SHIPPING=false` and `flags.json`, **owned** by the FeatureFlagSet.

Read `operator/crd.yaml`, then `operator/featureflags_operator.py`. Key ideas:
- **Schema validation in the CRD**: `kubectl apply` of `flags: {x: "yes"}` is rejected by the API server before your code ever runs.
- **Status subresource**: humans write `spec`, the operator writes `status`.
- **Pure function for desired state** (`build_configmap`), tested without a cluster. Reconcile = compute desired → create, or replace on 409.
- **ownerReferences** (`kopf.adopt`): delete the CR → Kubernetes garbage-collects the ConfigMap.
- **Resume handler**: after the operator restarts, it reconciles everything again (it may have missed events).
- **Errors**: `kopf.TemporaryError` → retry later with a delay.

Run it locally against kind (fastest dev loop):
```bash
cd operator
python3.13 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt pytest && pytest -q
kubectl apply -f crd.yaml
kopf run featureflags_operator.py --all-namespaces --standalone      # leave running
# another terminal:
kubectl apply -f operator/sample-featureflagset.yaml
kubectl -n orders-dev get ffs                     # TARGET / FLAGS columns from additionalPrinterColumns
kubectl -n orders-dev get cm checkout-flags -o yaml
kubectl -n orders-dev patch ffs checkout --type merge -p '{"spec":{"flags":{"express-shipping":true}}}'
kubectl -n orders-dev get cm checkout-flags -o jsonpath='{.data.FLAG_EXPRESS_SHIPPING}'   # true
kubectl -n orders-dev delete ffs checkout && kubectl -n orders-dev get cm checkout-flags  # gone (GC)
```

Then run it **in** the cluster with its own least-privilege identity:
```bash
docker build -t localhost:5001/featureflags-operator:dev operator && docker push localhost:5001/featureflags-operator:dev
kubectl apply -f operator/rbac-and-deployment.yaml
kubectl -n devlab-operators logs deploy/featureflags-operator -f
```

## Exercises
1. **Drift correction**: someone runs `kubectl edit cm checkout-flags` by hand. Today the operator doesn't notice. Add a handler on ConfigMaps labelled `app.kubernetes.io/managed-by=featureflags-operator` that re-applies the desired state. (This is what "reconcile" truly means.)
2. Add `status.conditions` with a `Ready` condition (type, status, reason, lastTransitionTime), the convention every mature operator follows.
3. Make order-service read `FLAG_NEW_CHECKOUT` via `envFrom` and log which checkout path it used. Change the flag; why don't running pods see it? (Env vars are read at start. Fixes: mount the ConfigMap as a file and re-read it, or roll the pods; discuss trade-offs.)
4. Compare with Java: read the Java Operator SDK "getting started" and sketch the same reconciler in Java. Same loop, different language.

## Explain it out loud
- CRD vs CR vs operator vs controller.
- Why must a reconcile function be idempotent?
- Why does an operator need RBAC, and why a ClusterRole here?
