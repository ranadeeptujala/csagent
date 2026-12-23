#!/usr/bin/env bash
# Stable Minikube UI: one port-forward (no Docker gateway). Same URLs on :8090.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"
NS=csagent-local
PORT="${CSAGENT_LOCAL_PORT:-8090}"
TARGET="svc/csagent-nginx"

port_busy() {
  lsof -iTCP:"${PORT}" -sTCP:LISTEN -n -P 2>/dev/null | grep -q .
}

pf_health() {
  curl -sf -o /dev/null -m 3 "http://127.0.0.1:${PORT}/" 2>/dev/null \
    && curl -sf -o /dev/null -m 5 "http://127.0.0.1:${PORT}/api/models/active" 2>/dev/null
}

free_port_for_forward() {
  if ! port_busy; then
    return 0
  fi
  if pf_health; then
    return 0
  fi
  echo "Port ${PORT} busy but /api unhealthy — stopping Docker gateway and old forwards …" >&2
  ./local-gateway.sh stop 2>/dev/null || true
  pkill -f "port-forward ${TARGET} ${PORT}:80" 2>/dev/null || true
  sleep 1
}

if port_busy; then
  if pf_health; then
    echo "Port ${PORT} already has working UI + API (curl OK)."
    echo "  http://127.0.0.1:${PORT}/"
    echo "  http://csagent.127.0.0.1.nip.io:${PORT}/"
    echo ""
    echo "If the browser still cannot reach the backend, stop mixed access:"
    echo "  ./local-gateway.sh stop && pkill -f 'port-forward svc/csagent-nginx ${PORT}:80'"
    echo "  then run: ./port-forward-ui.sh"
    exit 0
  fi
  free_port_for_forward
  if port_busy && ! pf_health; then
    echo "Port ${PORT} still in use — free it then re-run:" >&2
    lsof -iTCP:"${PORT}" -sTCP:LISTEN 2>/dev/null || true
    exit 1
  fi
  if pf_health; then
    echo "Port ${PORT} recovered — use http://127.0.0.1:${PORT}/"
    exit 0
  fi
fi

echo "UI + API at http://127.0.0.1:${PORT}/"
echo "         http://csagent.127.0.0.1.nip.io:${PORT}/"
echo "Leave this terminal open. Restarts automatically if kubectl drops."
echo "Ctrl+C to stop."
echo ""

while true; do
  if ! kubectl -n "$NS" get svc csagent-nginx >/dev/null 2>&1; then
    echo "csagent-nginx not found — deploy first: ./deploy-helm.sh or ./deploy-minikube.sh" >&2
    exit 1
  fi
  kubectl -n "$NS" port-forward "$TARGET" "${PORT}:80" --address=0.0.0.0 || true
  echo "port-forward ended — retry in 2s …" >&2
  sleep 2
done