#!/usr/bin/env bash
# Build local images (Minikube docker-env) and helm upgrade csagent + fluent-bit.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

NS="${CSAGENT_NS:-csagent-local}"
OBS_NS="${CSAGENT_OBS_NS:-observability}"
SKIP_BUILD=0
SKIP_DEPS=0
SKIP_FLUENT_BIT=0

usage() {
  cat <<'EOF'
Usage: ./deploy-helm.sh [options]

  --skip-build       Reuse csagent:local / nginx / payments-mcp images
  --skip-deps        Skip host Postgres :5433 check + LiteLLM start
  --skip-fluent-bit  Only helm/csagent chart (no log shipping)
  -h, --help
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-build) SKIP_BUILD=1; shift ;;
    --skip-deps) SKIP_DEPS=1; shift ;;
    --skip-fluent-bit) SKIP_FLUENT_BIT=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

command -v minikube >/dev/null || { echo "minikube required" >&2; exit 1; }
command -v kubectl >/dev/null || { echo "kubectl required" >&2; exit 1; }
command -v docker >/dev/null || { echo "docker required" >&2; exit 1; }
command -v helm >/dev/null || {
  echo "helm not found — install with: brew install helm" >&2
  exit 1
}

minikube status >/dev/null 2>&1 || minikube start

if [[ "$SKIP_DEPS" -eq 0 ]]; then
  if ! (nc -z localhost 5433 2>/dev/null || nc -z 127.0.0.1 5433 2>/dev/null); then
    echo "WARNING: Postgres not on :5433 — start it (e.g. docker start postgres-test) for RAG pgvector + players" >&2
  fi
  if ! curl -sf "http://localhost:4000/health/liveliness" >/dev/null 2>&1; then
    ./run-litellm.sh
  fi
fi

eval "$(minikube docker-env)"
if [[ "$SKIP_BUILD" -eq 0 ]]; then
  docker build -t csagent:local .
  docker build -f docker/Dockerfile.nginx -t csagent-ui-nginx:local .
  docker build -f docker/Dockerfile.payments-mcp -t payments-mcp:local .
fi

LITELLM_API_KEY="${LITELLM_API_KEY:-sk-litellm-local}"
APP_CHAT_PROVIDER="${APP_CHAT_PROVIDER:-google}"
[[ -f .env ]] && set -a && source .env && set +a

# cschatui release (or legacy svc) holds NodePort 30088 — free before csagent-nginx Service apply.
helm uninstall cschatui -n "${NS}" 2>/dev/null || true
kubectl -n "${NS}" delete deployment/cschatui svc/cschatui ingress/cschatui --ignore-not-found 2>/dev/null || true

if ! helm upgrade --install csagent "${ROOT}/helm/csagent" \
  -n "${NS}" --create-namespace \
  -f "${ROOT}/helm/csagent/values-minikube.yaml" \
  --take-ownership; then
  echo "If Ingress conflicts, run: kubectl -n ${NS} delete ingress csagent" >&2
  exit 1
fi

kubectl create secret generic csagent-secrets -n "${NS}" \
  --from-literal=APP_CHAT_PROVIDER="${APP_CHAT_PROVIDER}" \
  --from-literal=LITELLM_API_KEY="${LITELLM_API_KEY}" \
  --dry-run=client -o yaml | kubectl apply -f -

minikube addons enable ingress >/dev/null 2>&1 || true

kubectl -n "${NS}" rollout restart deployment/csagent deployment/csagent-nginx deployment/payments-mcp 2>/dev/null || true
kubectl -n "${NS}" rollout status deployment/csagent --timeout=300s
kubectl -n "${NS}" rollout status deployment/csagent-nginx --timeout=120s
kubectl -n "${NS}" rollout status deployment/payments-mcp --timeout=120s 2>/dev/null || true

if [[ "$SKIP_FLUENT_BIT" -eq 0 ]]; then
  helm upgrade --install fluent-bit "${ROOT}/helm/fluent-bit" \
    -n "${OBS_NS}" --create-namespace \
    --set logNamespace="${NS}" \
    --take-ownership
  kubectl -n "${OBS_NS}" rollout status daemonset/fluent-bit --timeout=120s 2>/dev/null || true
fi

NODE_IP="$(minikube ip)"
cat <<EOF

Helm deploy OK — namespace ${NS}
  helm list -n ${NS}
  UI NodePort: http://${NODE_IP}:30088/
  Port-forward: ./port-forward-ui.sh  → http://127.0.0.1:8090/
EOF