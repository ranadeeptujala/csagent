#!/usr/bin/env bash
# Build images, apply k8s/local manifests, and print UI + backend URLs (Minikube).
# Prefer Helm for the same stack: ./deploy-helm.sh — see helm/README.md
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

NS=csagent-local
UI_HOST="${CSAGENT_UI_HOST:-csagent.local}"
API_HOST="${CSAGENT_API_HOST:-api.csagent.local}"
SKIP_BUILD=0
SKIP_DEPS=0
SKIP_MINIKUBE_START=0

usage() {
  cat <<'EOF'
Usage: ./deploy-minikube.sh [options]

  --skip-build           Skip docker build (reuse csagent:local / csagent-ui-nginx:local)
  --skip-deps            Do not start host Postgres (pgvector RAG + players) / LiteLLM
  --skip-minikube-start  Fail if Minikube is not already running
  -h, --help             Show this help

Host deps (unless --skip-deps): Postgres :5433 (pgvector image; DBs test + cs_rag), LiteLLM if :4000 down.
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-build) SKIP_BUILD=1; shift ;;
    --skip-deps) SKIP_DEPS=1; shift ;;
    --skip-minikube-start) SKIP_MINIKUBE_START=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

command -v minikube >/dev/null 2>&1 || {
  echo "minikube is not installed. See https://minikube.sigs.k8s.io/docs/start/" >&2
  exit 1
}
command -v kubectl >/dev/null 2>&1 || {
  echo "kubectl is not installed." >&2
  exit 1
}
command -v docker >/dev/null 2>&1 || {
  echo "docker is not installed." >&2
  exit 1
}

if [[ "$SKIP_MINIKUBE_START" -eq 1 ]]; then
  minikube status >/dev/null 2>&1 || {
    echo "Minikube is not running (use without --skip-minikube-start to start it)." >&2
    exit 1
  }
else
  if ! minikube status >/dev/null 2>&1; then
    echo "Starting Minikube..."
    minikube start
  fi
fi

if [[ "$SKIP_DEPS" -eq 0 ]]; then
  echo "Starting host dependencies (Cassandra)..."
  docker compose up -d
  if ! (nc -z localhost 5433 2>/dev/null || nc -z 127.0.0.1 5433 2>/dev/null); then
    echo "WARNING: Postgres not on :5433 — start your container (e.g. docker start postgres-test)" >&2
  fi
  if ! curl -sf "http://localhost:4000/health/liveliness" >/dev/null 2>&1; then
    echo "LiteLLM not up on :4000 — starting via ./run-litellm.sh ..."
    ./run-litellm.sh
  else
    echo "LiteLLM already healthy on :4000"
  fi
fi

echo "Using Minikube Docker daemon for image builds..."
# shellcheck disable=SC2046
eval "$(minikube docker-env)"

if [[ "$SKIP_BUILD" -eq 0 ]]; then
  echo "Building csagent:local (may take several minutes)..."
  docker build -t csagent:local .
  echo "Building csagent-ui-nginx:local..."
  docker build -f docker/Dockerfile.nginx -t csagent-ui-nginx:local .
  echo "Building payments-mcp:local..."
  docker build -f docker/Dockerfile.payments-mcp -t payments-mcp:local .
else
  echo "Skipping image build (--skip-build)."
fi

LITELLM_API_KEY="${LITELLM_API_KEY:-sk-litellm-local}"
APP_CHAT_PROVIDER="${APP_CHAT_PROVIDER:-google}"
if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

echo "Applying Kubernetes manifests..."
kubectl apply -f k8s/local/namespace.yaml
kubectl apply -f k8s/local/csagent-config.yaml
kubectl apply -f k8s/local/redis-deployment.yaml
kubectl apply -f k8s/local/csagent-deployment.yaml
kubectl apply -f k8s/local/nginx-deployment.yaml
kubectl apply -f k8s/local/payments-mcp-deployment.yaml
echo "Enabling Minikube Ingress (internal domains)..."
minikube addons enable ingress >/dev/null 2>&1 || minikube addons enable ingress
kubectl -n ingress-nginx wait --for=condition=ready pod -l app.kubernetes.io/component=controller --timeout=180s 2>/dev/null || true
kubectl apply -f k8s/local/ingress.yaml

if [[ "$SKIP_BUILD" -eq 0 ]]; then
  echo "Restarting pods to pick up new local images..."
  kubectl -n "$NS" rollout restart deployment/csagent deployment/csagent-nginx deployment/payments-mcp
fi

SECRET_FROM=()
SECRET_FROM+=(--from-literal=APP_CHAT_PROVIDER="${APP_CHAT_PROVIDER}")
SECRET_FROM+=(--from-literal=LITELLM_API_KEY="${LITELLM_API_KEY:-sk-litellm-local}")
if [[ -n "${AWS_BEARER_TOKEN_BEDROCK:-}" ]]; then
  SECRET_FROM+=(--from-literal=AWS_BEARER_TOKEN_BEDROCK="${AWS_BEARER_TOKEN_BEDROCK}")
fi
if [[ -n "${AWS_DEFAULT_REGION:-}" ]]; then
  SECRET_FROM+=(--from-literal=AWS_DEFAULT_REGION="${AWS_DEFAULT_REGION}")
fi

kubectl create secret generic csagent-secrets \
  --namespace="$NS" \
  "${SECRET_FROM[@]}" \
  --dry-run=client -o yaml | kubectl apply -f -

echo "Waiting for rollouts..."
kubectl -n "$NS" rollout status deployment/csagent --timeout=300s
kubectl -n "$NS" rollout status deployment/csagent-nginx --timeout=120s
kubectl -n "$NS" rollout status deployment/payments-mcp --timeout=120s
NODE_IP="$(minikube ip)"
UI_PORT=30088
BACKEND_PORT=30080

# NodePort is reliable on Mac Docker driver (`minikube service --url` can hang).
NGINX_URL="http://${NODE_IP}:${UI_PORT}"

BACKEND_URL="http://${NODE_IP}:${BACKEND_PORT}"
API_VIA_NGINX="${NGINX_URL%/}/api"
UI_DOMAIN="http://${UI_HOST}"
API_DOMAIN="http://${API_HOST}"
API_VIA_UI_DOMAIN="${UI_DOMAIN}/api"

cat <<EOF

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 csagent deployed to namespace: ${NS}
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

 Preferred (no kubectl port-forward) — DNS + Ingress on :80:
   ./minikube-internal-access.sh apply
   sudo minikube tunnel    # leave running
   → http://csagent.127.0.0.1.nip.io/   (no /etc/hosts)
   → http://${UI_DOMAIN}/               (optional: add hosts — ./minikube-internal-access.sh print-hosts)

 Fallback gateway (port-forward + Docker :8090):
   ./local-gateway.sh start
   → http://127.0.0.1:8090

 API via UI: ${UI_DOMAIN}/api/
 Backend:    http://${API_HOST}/api/models/active

 Fallback NodePort / tunnel:
   UI:  ${NGINX_URL}
   API: ${BACKEND_URL}/api/models/active

 Port-forward:
   kubectl -n ${NS} port-forward svc/csagent-nginx 8088:80
   kubectl -n ${NS} port-forward svc/csagent 8080:8080

 Pods / ingress:
   kubectl -n ${NS} get pods,ingress
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
EOF