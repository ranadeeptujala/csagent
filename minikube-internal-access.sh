#!/usr/bin/env bash
# Access csagent on Minikube via Ingress + DNS (no kubectl port-forward).
# Mac Docker driver: run `minikube tunnel` so Ingress listens on 127.0.0.1:80.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

UI_HOST="${CSAGENT_UI_HOST:-csagent.local}"
API_HOST="${CSAGENT_API_HOST:-api.csagent.local}"
UI_NIP="${CSAGENT_UI_HOST_ALT:-csagent.127.0.0.1.nip.io}"
API_NIP="${CSAGENT_API_HOST_ALT:-api.csagent.127.0.0.1.nip.io}"
NS=csagent-local
PID_FILE="${TMPDIR:-/tmp}/csagent-minikube-tunnel.pid"
LOG_FILE="${TMPDIR:-/tmp}/csagent-minikube-tunnel.log"

hosts_line() {
  echo "127.0.0.1  ${UI_HOST} ${API_HOST} ${UI_NIP} ${API_NIP}"
}

apply_ingress() {
  minikube addons enable ingress >/dev/null 2>&1 || true
  kubectl apply -f k8s/local/ingress.yaml
}

wait_ingress() {
  kubectl -n ingress-nginx wait --for=condition=ready pod -l app.kubernetes.io/component=controller --timeout=120s 2>/dev/null || true
}

probe() {
  curl -sf -o /dev/null -H "Host: ${UI_NIP}" "http://127.0.0.1/api/models/active" 2>/dev/null
}

stop_tunnel() {
  if [[ -f "$PID_FILE" ]]; then
    kill "$(cat "$PID_FILE")" 2>/dev/null || true
    rm -f "$PID_FILE"
  fi
  pkill -f "minikube tunnel" 2>/dev/null || true
}

start_tunnel() {
  stop_tunnel
  if probe; then
    echo "Ingress already reachable on 127.0.0.1:80"
    return 0
  fi
  echo "Starting minikube tunnel (sudo — binds Ingress to 127.0.0.1:80)..."
  echo "Log: ${LOG_FILE}"
  if [[ "$(id -u)" -eq 0 ]]; then
    nohup minikube tunnel >>"$LOG_FILE" 2>&1 &
    echo $! >"$PID_FILE"
  else
    echo "Run in another terminal and leave it open:" >&2
    echo "  sudo minikube tunnel" >&2
    echo "" >&2
    echo "Or:" >&2
    echo "  sudo $0 start" >&2
    return 1
  fi
  for _ in $(seq 1 45); do
    probe && return 0
    sleep 2
  done
  echo "Tunnel started but probe failed — check ${LOG_FILE}" >&2
  return 1
}

usage() {
  cat <<EOF
Usage: $0 {start|stop|status|print-hosts|apply}

Access without kubectl port-forward:
  1. ./deploy-helm.sh  (or ./deploy-minikube.sh)
  2. sudo $0 start        # minikube tunnel → 127.0.0.1:80
  3. Open UI (no :port needed):

No /etc/hosts (nip.io):
  http://${UI_NIP}/
  http://${UI_NIP}/api/models/active

With /etc/hosts (optional cleaner names):
  sudo sh -c 'echo "$(hosts_line)" >> /etc/hosts'
  http://${UI_HOST}/

stop       Stop background tunnel (if started with sudo $0 start)
status     Probe URLs
apply      Re-apply ingress only
EOF
}

cmd="${1:-status}"
case "$cmd" in
  print-hosts)
    hosts_line
    ;;
  apply)
    apply_ingress
    wait_ingress
    ;;
  stop)
    stop_tunnel
    echo "Stopped minikube tunnel helper."
    ;;
  start)
    apply_ingress
    wait_ingress
    start_tunnel || exit 1
    ;;
  status)
    apply_ingress >/dev/null 2>&1 || true
  esac

if [[ "$cmd" == "status" ]] || [[ "$cmd" == "start" ]]; then
  ok=0
  probe && ok=1
  cat <<EOF

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 csagent — internal DNS (no port-forward)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

 Tunnel: $([[ "$ok" -eq 1 ]] && echo "OK" || echo "run: sudo minikube tunnel")

 Browser (nip.io, no hosts file):
   http://${UI_NIP}/
   http://${UI_NIP}/api/models/active

 Optional /etc/hosts:
   $(hosts_line)

 Then:
   http://${UI_HOST}/

 Stop tunnel: $0 stop
 Fallback (port-forward gateway): ./local-gateway.sh start → :8090
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
EOF
  [[ "$cmd" == "start" ]] && [[ "$ok" -eq 0 ]] && exit 1
fi