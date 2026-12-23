#!/usr/bin/env bash
# Stop csagent on Minikube: port-forward/gateway, then scale or remove workloads.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

NS="${CSAGENT_NS:-csagent-local}"
OBS_NS="${CSAGENT_OBS_NS:-observability}"
MODE=scale
STOP_MINIKUBE=0
STOP_FLUENT_BIT=0

usage() {
  cat <<'EOF'
Usage: ./stop-csagent.sh [options]

  (default)       Stop UI access + scale csagent-local deployments to 0
  --access-only   Stop port-forward / local-gateway only (pods keep running)
  --delete        Delete namespace csagent-local (full remove from cluster)
  --minikube      After stop, run minikube stop (saves Mac resources)
  --fluent-bit    Also scale observability Fluent Bit DaemonSet to 0
  -h, --help

Start again: minikube start (if stopped); ./deploy-helm.sh --skip-deps; ./port-forward-ui.sh
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --access-only) MODE=access; shift ;;
    --delete) MODE=delete; shift ;;
    --minikube) STOP_MINIKUBE=1; shift ;;
    --fluent-bit) STOP_FLUENT_BIT=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

stop_access() {
  echo "Stopping UI access (port-forward / gateway)..."
  ./local-gateway.sh stop 2>/dev/null || true
  pkill -f "port-forward svc/csagent-nginx" 2>/dev/null || true
  pkill -f "port-forward svc/csagent " 2>/dev/null || true
}

scale_down() {
  if ! kubectl cluster-info >/dev/null 2>&1; then
    echo "kubectl not reachable — skipping cluster scale." >&2
    return 0
  fi
  if ! kubectl get namespace "$NS" >/dev/null 2>&1; then
    echo "Namespace ${NS} not found — nothing to scale."
    return 0
  fi
  echo "Scaling deployments in ${NS} to 0..."
  kubectl -n "$NS" scale deployment --all --replicas=0
  if [[ "$STOP_FLUENT_BIT" -eq 1 ]] && kubectl get namespace "$OBS_NS" >/dev/null 2>&1; then
    echo "Scaling Fluent Bit in ${OBS_NS} to 0..."
    kubectl -n "$OBS_NS" scale daemonset fluent-bit --replicas=0 2>/dev/null || true
  fi
}

delete_ns() {
  if ! kubectl cluster-info >/dev/null 2>&1; then
    echo "kubectl not reachable." >&2
    exit 1
  fi
  echo "Deleting namespace ${NS}..."
  kubectl delete namespace "$NS" --timeout=120s 2>/dev/null || true
  if [[ "$STOP_FLUENT_BIT" -eq 1 ]]; then
    echo "Deleting namespace ${OBS_NS}..."
    kubectl delete namespace "$OBS_NS" --timeout=120s 2>/dev/null || true
  fi
}

stop_access

case "$MODE" in
  access)
    echo "Done (access only — pods still running in ${NS})."
    ;;
  scale)
    scale_down
    echo "Done. Workloads scaled to 0 in ${NS}."
    echo "Restore: ./deploy-helm.sh --skip-deps  (or ./deploy-minikube.sh --skip-deps)"
    ;;
  delete)
    delete_ns
    echo "Done. Redeploy: ./deploy-helm.sh  (or ./deploy-minikube.sh)"
    ;;
esac

if [[ "$STOP_MINIKUBE" -eq 1 ]]; then
  echo "Stopping Minikube..."
  minikube stop
fi