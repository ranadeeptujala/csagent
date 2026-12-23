#!/usr/bin/env bash
# Local access to Minikube csagent UI/API (docker driver on Mac cannot use node IP :80).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

UI_HOST="${CSAGENT_UI_HOST:-csagent.local}"
API_HOST="${CSAGENT_API_HOST:-api.csagent.local}"
# No /etc/hosts required — resolves to 127.0.0.1 via public DNS
UI_HOST_ALT="${CSAGENT_UI_HOST_ALT:-csagent.127.0.0.1.nip.io}"
API_HOST_ALT="${CSAGENT_API_HOST_ALT:-api.csagent.127.0.0.1.nip.io}"
NS=csagent-local
UI_PF_PORT=18088
API_PF_PORT=18081
GATEWAY_PORT=8090
PID_DIR="${TMPDIR:-/tmp}"
UI_PF_PID="$PID_DIR/csagent-ui-pf.pid"
API_PF_PID="$PID_DIR/csagent-api-pf.pid"

hosts_line() {
  echo "127.0.0.1  ${UI_HOST} ${API_HOST}"
}

has_hosts() {
  grep -q "${UI_HOST}" /etc/hosts 2>/dev/null && grep "${UI_HOST}" /etc/hosts | grep -q '127\.0\.0\.1'
}

usage() {
  cat <<EOF
Usage: ./local-gateway.sh {start|stop|status|print-hosts}

  start        Port-forward + docker gateway (:80 and :${GATEWAY_PORT})
  stop         Stop port-forwards and gateway
  status       Show URLs
  print-hosts  Line to add to /etc/hosts

Domains (requires /etc/hosts once):
  http://${UI_HOST}
  http://${API_HOST}/api/models/active

No hosts file:
  http://127.0.0.1:${GATEWAY_PORT}
EOF
}

kill_pidfile() {
  local f="$1"
  if [[ -f "$f" ]]; then
    kill "$(cat "$f")" 2>/dev/null || true
    rm -f "$f"
  fi
}

docker_on_host() {
  if [[ -n "${DOCKER_HOST:-}" ]]; then
    DOCKER_HOST= docker "$@"
  else
    docker "$@"
  fi
}

docker_compose_on_host() {
  if [[ -n "${DOCKER_HOST:-}" ]]; then
    DOCKER_HOST= docker compose "$@"
  else
    docker compose "$@"
  fi
}

pf_loop() {
  local ns="$1" target="$2" ports="$3"
  while true; do
    kubectl -n "$ns" port-forward "$target" "$ports" --address=127.0.0.1 || true
    sleep 2
  done
}

start_pf() {
  kill_pidfile "$UI_PF_PID"
  kill_pidfile "$API_PF_PID"
  nohup bash -c "$(declare -f pf_loop); pf_loop '$NS' 'svc/csagent-nginx' '${UI_PF_PORT}:80'" \
    >>"${PID_DIR}/csagent-ui-pf.log" 2>&1 </dev/null &
  echo $! >"$UI_PF_PID"
  disown -h "$(cat "$UI_PF_PID")" 2>/dev/null || true
  nohup bash -c "$(declare -f pf_loop); pf_loop '$NS' 'svc/csagent' '${API_PF_PORT}:8080'" \
    >>"${PID_DIR}/csagent-api-pf.log" 2>&1 </dev/null &
  echo $! >"$API_PF_PID"
  disown -h "$(cat "$API_PF_PID")" 2>/dev/null || true
  for _ in $(seq 1 15); do
    curl -sf "http://127.0.0.1:${UI_PF_PORT}/" >/dev/null 2>&1 && break
    sleep 1
  done
}

stop_all() {
  kill_pidfile "$UI_PF_PID"
  kill_pidfile "$API_PF_PID"
  pkill -f "port-forward svc/csagent-nginx ${UI_PF_PORT}:80" 2>/dev/null || true
  pkill -f "port-forward svc/csagent ${API_PF_PORT}:8080" 2>/dev/null || true
  docker_compose_on_host -p csagent-gateway -f docker-compose.local-gateway.yml down 2>/dev/null || true
  docker_on_host rm -f csagent-local-gateway csagent-csagent-local-gateway-1 2>/dev/null || true
}

gateway_running_on_host() {
  docker_on_host ps --format '{{.Names}}' 2>/dev/null | grep -qE 'csagent-local-gateway|csagent-csagent-local-gateway'
}

verify_stack() {
  curl -sf "http://127.0.0.1:${UI_PF_PORT}/" >/dev/null
  curl -sf "http://127.0.0.1:${UI_PF_PORT}/api/models/active" >/dev/null
}

cmd="${1:-start}"
case "$cmd" in
  print-hosts)
    hosts_line
    exit 0
    ;;
  status)
    [[ -f "$UI_PF_PID" ]] && kill -0 "$(cat "$UI_PF_PID")" 2>/dev/null && echo "UI port-forward: :${UI_PF_PORT}" || echo "UI port-forward: down"
    [[ -f "$API_PF_PID" ]] && kill -0 "$(cat "$API_PF_PID")" 2>/dev/null && echo "API port-forward: :${API_PF_PORT}" || echo "API port-forward: down"
    docker_compose_on_host -p csagent-gateway -f docker-compose.local-gateway.yml ps 2>/dev/null | tail -n +2 || true
    echo ""
    echo "Domains (no /etc/hosts needed):"
    echo "  http://${UI_HOST_ALT}:${GATEWAY_PORT}"
    echo "  http://${API_HOST_ALT}:${GATEWAY_PORT}/api/models/active"
    if has_hosts; then
      echo "  http://${UI_HOST}:${GATEWAY_PORT}"
      echo "  http://${UI_HOST}  (port 80)"
    else
      echo "Optional hosts: sudo sh -c 'echo \"$(hosts_line)\" >> /etc/hosts'"
    fi
    echo "IP: http://127.0.0.1:${GATEWAY_PORT}"
    exit 0
    ;;
  stop)
    stop_all
    echo "Stopped."
    exit 0
    ;;
  start)
    command -v kubectl >/dev/null || { echo "kubectl missing" >&2; exit 1; }
    kubectl -n "$NS" get svc csagent-nginx >/dev/null 2>&1 || {
      echo "csagent not deployed — run: ./deploy-helm.sh" >&2
      exit 1
    }
    if ! has_hosts; then
      echo "" >&2
      echo "For http://${UI_HOST} (no :${GATEWAY_PORT}), add to /etc/hosts:" >&2
      echo "  sudo sh -c 'echo \"$(hosts_line)\" >> /etc/hosts'" >&2
      echo "" >&2
    fi
    start_pf
    verify_stack || { echo "kubectl port-forward failed" >&2; exit 1; }
    if gateway_running_on_host; then
      docker_on_host restart "$(docker_on_host ps --format '{{.Names}}' | grep -E 'csagent-local-gateway|csagent-csagent-local-gateway' | head -1)" >/dev/null 2>&1 || true
    else
      docker_compose_on_host -p csagent-gateway -f docker-compose.local-gateway.yml up -d || {
        echo "Gateway docker failed (port ${GATEWAY_PORT} busy?). Is another gateway container running?" >&2
        exit 1
      }
    fi
    sleep 1
    gw=$(curl -sS -o /dev/null -w "%{http_code}" "http://127.0.0.1:${GATEWAY_PORT}/" || echo 000)
    gw_api=$(curl -sS -o /dev/null -w "%{http_code}" "http://127.0.0.1:${GATEWAY_PORT}/api/models/active" || echo 000)
    cat <<EOF

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 csagent gateway
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

 Domains (no /etc/hosts):
   http://${UI_HOST_ALT}:${GATEWAY_PORT}
   http://${API_HOST_ALT}:${GATEWAY_PORT}/api/

 Short local names (add /etc/hosts once):
   sudo sh -c 'echo "$(hosts_line)" >> /etc/hosts'
   → http://${UI_HOST}:${GATEWAY_PORT}  or  http://${UI_HOST}

 IP:
   http://127.0.0.1:${GATEWAY_PORT}

 Logs: ${PID_DIR}/csagent-ui-pf.log
 Stop: ./local-gateway.sh stop
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
EOF
    [[ "$gw" != "200" ]] && echo "WARNING: gateway :${GATEWAY_PORT}/ returned $gw" >&2
    [[ "$gw_api" != "200" ]] && echo "WARNING: gateway :${GATEWAY_PORT}/api/ returned $gw_api (restart: ./local-gateway.sh stop && ./local-gateway.sh start)" >&2
    ;;
  -h|--help)
    usage
    ;;
  *)
    usage >&2
    exit 1
    ;;
esac