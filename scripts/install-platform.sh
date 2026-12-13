#!/usr/bin/env bash
# Installs the "platform" a real company's platform team would provide, via Helm (a package manager
# for Kubernetes). Each chart installs OPERATORS + their CRDs. Takes ~10 minutes on a laptop.
set -euo pipefail
cd "$(dirname "$0")/.."

helm repo add metrics-server https://kubernetes-sigs.github.io/metrics-server/
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
helm repo add jetstack https://charts.jetstack.io
helm repo add open-telemetry https://open-telemetry.github.io/opentelemetry-helm-charts
helm repo add cnpg https://cloudnative-pg.github.io/charts
helm repo add jenkins https://charts.jenkins.io
helm repo update

echo ">> metrics-server (CPU/memory metrics for HPA and 'kubectl top')"
helm upgrade --install metrics-server metrics-server/metrics-server -n kube-system \
  --set 'args={--kubelet-insecure-tls}'            # kind's kubelets use self-signed certs (lab only)

echo ">> kube-prometheus-stack (Prometheus Operator + Prometheus + Alertmanager + Grafana)"
helm upgrade --install kps prometheus-community/kube-prometheus-stack -n observability --create-namespace \
  --set prometheus.prometheusSpec.serviceMonitorSelectorNilUsesHelmValues=false \
  --set prometheus.prometheusSpec.podMonitorSelectorNilUsesHelmValues=false \
  --set prometheus.prometheusSpec.ruleSelectorNilUsesHelmValues=false   # pick up ServiceMonitors from ALL namespaces

echo ">> cert-manager (issues TLS certs; the OpenTelemetry Operator's webhook needs it)"
helm upgrade --install cert-manager jetstack/cert-manager -n cert-manager --create-namespace \
  --set crds.enabled=true --wait

echo ">> OpenTelemetry Operator"
helm upgrade --install otel-operator open-telemetry/opentelemetry-operator -n observability \
  --set manager.collectorImage.repository=otel/opentelemetry-collector-k8s --wait

echo ">> CloudNativePG operator"
helm upgrade --install cnpg cnpg/cloudnative-pg -n cnpg-system --create-namespace --wait

echo ">> Waiting for CRDs to be registered"
kubectl wait --for=condition=Established --timeout=120s \
  crd/clusters.postgresql.cnpg.io crd/servicemonitors.monitoring.coreos.com \
  crd/instrumentations.opentelemetry.io crd/opentelemetrycollectors.opentelemetry.io

echo ">> Our platform objects: namespaces, deployer identity, quotas, databases, tracing"
kubectl apply -f k8s/platform/00-namespaces.yaml
kubectl apply -f k8s/platform/
kubectl apply -f k8s/observability/

echo ">> Jenkins"
helm upgrade --install jenkins jenkins/jenkins -n jenkins -f jenkins/values.yaml --wait --timeout 10m

echo ">> Our own operator's CRD"
kubectl apply -f operator/crd.yaml

echo
echo "Platform ready. Next:"
echo "  kubectl -n orders-dev get clusters.postgresql.cnpg.io     # wait for 'Cluster in healthy state'"
echo "  kubectl -n jenkins get secret jenkins -o jsonpath='{.data.jenkins-admin-password}' | base64 -d; echo"
echo "  kubectl -n jenkins port-forward svc/jenkins 8080:8080"
