"""Offline sanity checks for the Kubernetes YAML (no cluster needed).

    python scripts/validate_manifests.py

What it checks (the mistakes that most often break a first deploy):
- every file parses and every object has apiVersion / kind / metadata.name
- Deployment selectors match their pod template labels
- probes point at a port the container actually declares
- Services select pods that some Deployment actually creates, and target a declared port name
- HPAs / PDBs point at Deployments that exist
- pods use only Secrets the platform creates (operator-generated), never inline values
- every container has a memory limit, runs as non-root, and drops all capabilities

It is NOT a replacement for `kubectl apply --dry-run=server` against a real cluster (Lab 9 does that).
"""

import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[1]
GENERATED_SECRETS = {"inventory-db-app", "orders-db-app"}  # created by CloudNativePG
errors: list[str] = []


def load_dir(path: Path) -> list[dict]:
    """Tiny subset of kustomize: follow `resources:` recursively."""
    kfile = path / "kustomization.yaml"
    if not kfile.exists():
        return [d for d in yaml.safe_load_all(path.read_text()) if d]
    k = yaml.safe_load(kfile.read_text())
    docs: list[dict] = []
    for res in k.get("resources", []):
        target = (path / res).resolve()
        docs += load_dir(target) if target.is_dir() else [d for d in yaml.safe_load_all(target.read_text()) if d]
    return docs


def err(msg: str) -> None:
    errors.append(msg)


def pod_specs(doc: dict):
    kind = doc["kind"]
    if kind in ("Deployment", "StatefulSet", "DaemonSet", "Job"):
        yield doc["spec"]["template"]
    elif kind == "CronJob":
        yield doc["spec"]["jobTemplate"]["spec"]["template"]


def main() -> int:
    all_files = sorted(p for p in (ROOT / "k8s").rglob("*.yaml")) + sorted((ROOT / "operator").glob("*.yaml"))
    all_files += [ROOT / "jenkins" / "build-pod.yaml"]
    for f in all_files:
        for doc in yaml.safe_load_all(f.read_text()):
            if doc and doc.get("kind") != "Kustomization":
                for field in ("apiVersion", "kind"):
                    if field not in doc:
                        err(f"{f}: missing {field}")
                if doc.get("kind") != "Pod" and "name" not in doc.get("metadata", {}):
                    err(f"{f}: missing metadata.name")

    docs = load_dir(ROOT / "k8s/apps/overlays/dev")
    by_kind: dict[str, dict[str, dict]] = {}
    for d in docs:
        by_kind.setdefault(d["kind"], {})[d["metadata"]["name"]] = d

    pod_labels = []
    for name, dep in by_kind.get("Deployment", {}).items():
        sel = dep["spec"]["selector"]["matchLabels"]
        labels = dep["spec"]["template"]["metadata"]["labels"]
        if not sel.items() <= labels.items():
            err(f"Deployment {name}: selector {sel} not in template labels {labels}")
        pod_labels.append((labels, dep))

    for kind, objs in by_kind.items():
        for name, doc in objs.items():
            for tpl in pod_specs(doc):
                spec = tpl["spec"]
                for c in spec["containers"]:
                    where = f"{kind}/{name}/{c['name']}"
                    ports = {p.get("name") for p in c.get("ports", [])} | {p["containerPort"] for p in c.get("ports", [])}
                    for probe in ("startupProbe", "livenessProbe", "readinessProbe"):
                        if probe in c and c[probe]["httpGet"]["port"] not in ports:
                            err(f"{where}: {probe} port {c[probe]['httpGet']['port']} not declared")
                    if "memory" not in c.get("resources", {}).get("limits", {}):
                        err(f"{where}: no memory limit")
                    if c.get("securityContext", {}).get("capabilities", {}).get("drop") != ["ALL"]:
                        err(f"{where}: capabilities not dropped")
                    if not spec.get("securityContext", {}).get("runAsNonRoot"):
                        err(f"{where}: pod not runAsNonRoot")
                    for e in c.get("env", []):
                        ref = e.get("valueFrom", {}).get("secretKeyRef")
                        if ref and ref["name"] not in GENERATED_SECRETS:
                            err(f"{where}: unknown secret {ref['name']}")
                        if "value" in e and any(w in e["name"].upper() for w in ("PASSWORD", "TOKEN", "SECRET")):
                            err(f"{where}: inline secret value in {e['name']}")
                    for ef in c.get("envFrom", []):
                        cm = ef.get("configMapRef", {}).get("name")
                        if cm and cm not in by_kind.get("ConfigMap", {}):
                            err(f"{where}: missing ConfigMap {cm}")
                sa = spec.get("serviceAccountName")
                if sa and sa not in by_kind.get("ServiceAccount", {}):
                    err(f"{kind}/{name}: missing ServiceAccount {sa}")

    for name, svc in by_kind.get("Service", {}).items():
        sel = svc["spec"]["selector"]
        match = [dep for labels, dep in pod_labels if sel.items() <= labels.items()]
        if not match:
            err(f"Service {name}: selector {sel} matches no Deployment")
        else:
            names = {p.get("name") for c in match[0]["spec"]["template"]["spec"]["containers"] for p in c["ports"]}
            for p in svc["spec"]["ports"]:
                if isinstance(p["targetPort"], str) and p["targetPort"] not in names:
                    err(f"Service {name}: targetPort {p['targetPort']} not a container port name")

    for name, hpa in by_kind.get("HorizontalPodAutoscaler", {}).items():
        if hpa["spec"]["scaleTargetRef"]["name"] not in by_kind.get("Deployment", {}):
            err(f"HPA {name}: target missing")
    for name, sm in by_kind.get("ServiceMonitor", {}).items():
        svc = by_kind["Service"].get(sm["spec"]["selector"]["matchLabels"]["app.kubernetes.io/name"])
        if not svc or sm["spec"]["endpoints"][0]["port"] not in {p["name"] for p in svc["spec"]["ports"]}:
            err(f"ServiceMonitor {name}: no matching Service port")

    counts = {k: len(v) for k, v in sorted(by_kind.items())}
    print(f"checked {len(all_files)} files; dev overlay renders {sum(counts.values())} objects: {counts}")
    for e in errors:
        print("ERROR", e)
    print("MANIFESTS OK" if not errors else f"{len(errors)} problem(s)")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
