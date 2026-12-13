#!/usr/bin/env bash
# Creates a local registry + a kind cluster that can pull from it.
# Based on the official guide: https://kind.sigs.k8s.io/docs/user/local-registry/
# (If anything here disagrees with that page, the page wins: it is maintained, this copy is not.)
set -euo pipefail

reg_name='kind-registry'
reg_port='5001'

# 1. Registry container (images pushed to localhost:5001 from your laptop)
if [ "$(docker inspect -f '{{.State.Running}}' "${reg_name}" 2>/dev/null || true)" != 'true' ]; then
  docker run -d --restart=always -p "127.0.0.1:${reg_port}:5000" --network bridge --name "${reg_name}" registry:3
fi

# 2. Cluster
kind create cluster --config "$(dirname "$0")/kind-config.yaml"

# 3. Tell containerd on every node: "localhost:5001" really means http://kind-registry:5000
REGISTRY_DIR="/etc/containerd/certs.d/localhost:${reg_port}"
for node in $(kind get nodes --name devlab); do
  docker exec "${node}" mkdir -p "${REGISTRY_DIR}"
  printf '[host."http://%s:5000"]\n' "${reg_name}" | docker exec -i "${node}" cp /dev/stdin "${REGISTRY_DIR}/hosts.toml"
done

# 4. Put the registry on the cluster's Docker network so nodes AND pods can reach it by name
if [ "$(docker inspect -f='{{json .NetworkSettings.Networks.kind}}' "${reg_name}")" = 'null' ]; then
  docker network connect "kind" "${reg_name}"
fi

# 5. Advertise the registry (standard discovery ConfigMap)
kubectl apply -f - <<YAML
apiVersion: v1
kind: ConfigMap
metadata:
  name: local-registry-hosting
  namespace: kube-public
data:
  localRegistryHosting.v1: |
    host: "localhost:${reg_port}"
    help: "https://kind.sigs.k8s.io/docs/user/local-registry/"
YAML

kubectl get nodes -o wide
