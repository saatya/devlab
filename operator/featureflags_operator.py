"""A small but real Kubernetes operator, written with kopf (Kubernetes Operator Pythonic Framework).

THE OPERATOR PATTERN (same idea as CloudNativePG, Prometheus Operator, OTel Operator):
    1. A human declares DESIRED state in a custom resource (FeatureFlagSet).
    2. The operator WATCHES those resources.
    3. On every change (and on restart) it RECONCILES: compute what should exist,
       compare with what does exist, create/update to converge. Idempotent, always.
    4. It reports back in .status.

What this one does: turns a FeatureFlagSet into a ConfigMap that apps mount or read
as env vars. The ConfigMap is OWNED by the FeatureFlagSet (ownerReference), so deleting
the FeatureFlagSet makes Kubernetes garbage-collect the ConfigMap automatically.

Run locally against your kind cluster:   kopf run featureflags_operator.py --all-namespaces --standalone
"""

import json

import kopf
import kubernetes
from kubernetes.client.exceptions import ApiException

GROUP, VERSION, PLURAL = "devlab.io", "v1", "featureflagsets"


def build_configmap(name: str, namespace: str, flags: dict[str, bool], owner: str) -> dict:
    """PURE function (no I/O): desired ConfigMap for a FeatureFlagSet. Unit-tested without a cluster."""
    data = {f"FLAG_{key.upper().replace('-', '_')}": str(value).lower() for key, value in sorted(flags.items())}
    data["flags.json"] = json.dumps(dict(sorted(flags.items())), separators=(",", ":"))
    return {
        "apiVersion": "v1",
        "kind": "ConfigMap",
        "metadata": {
            "name": name,
            "namespace": namespace,
            "labels": {"app.kubernetes.io/managed-by": "featureflags-operator", "devlab.io/flagset": owner},
        },
        "data": data,
    }


@kopf.on.startup()
def configure(settings: kopf.OperatorSettings, **_):
    settings.posting.level = 20  # post Kubernetes Events at INFO and above (`kubectl describe ffs ...`)
    try:
        kubernetes.config.load_incluster_config()   # inside a pod: use the pod's ServiceAccount token
    except kubernetes.config.ConfigException:
        kubernetes.config.load_kube_config()        # on your laptop: use ~/.kube/config


@kopf.on.create(GROUP, VERSION, PLURAL)
@kopf.on.update(GROUP, VERSION, PLURAL, field="spec")
@kopf.on.resume(GROUP, VERSION, PLURAL)              # re-reconcile everything after operator restarts
def reconcile(spec, name, namespace, body, logger, **_):
    desired = build_configmap(spec["targetConfigMap"], namespace, spec.get("flags", {}), owner=name)
    kopf.adopt(desired, owner=body)                  # sets ownerReferences -> garbage collection

    api = kubernetes.client.CoreV1Api()
    try:
        api.create_namespaced_config_map(namespace, desired)
        action = "created"
    except ApiException as e:
        if e.status != 409:                          # 409 Conflict = already exists -> update instead
            raise kopf.TemporaryError(f"API error {e.status}", delay=10) from e   # kopf retries later
        api.replace_namespaced_config_map(desired["metadata"]["name"], namespace, desired)
        action = "updated"

    logger.info(f"ConfigMap {desired['metadata']['name']} {action}")
    # The return value is stored in .status.reconcile (shown in `kubectl get ffs`).
    return {"configMap": desired["metadata"]["name"], "flagCount": len(spec.get("flags", {})), "action": action}
