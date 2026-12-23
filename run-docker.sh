#!/usr/bin/env bash
# Start full csagent stack in Docker (no Minikube).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

COMPOSE=(
  docker compose -p csagent
  -f docker-compose.yml
  -f docker-compose.litellm.yml
  -f docker-compose.stack.yml
  -f docker-compose.stack-external-observability.yml
)

echo "Loki/Grafana: host URLs from .env only (no Grafana bundled in this repo)"
if ! curl -sf "http://localhost:3100/ready" >/dev/null 2>&1; then
  echo "WARNING: Loki not responding on :3100 — ensure Loki is up or set LOKI_BASE_URL in .env" >&2
fi

echo "Postgres: host :5433 (your existing install, e.g. postgres-test)"
if ! (nc -z localhost 5433 2>/dev/null || nc -z 127.0.0.1 5433 2>/dev/null); then
  echo "WARNING: nothing listening on :5433 — start your Postgres or set PLAYER_DB_URL in .env" >&2
fi

if [[ "${LITELLM_CHAT_MODEL:-cs-gemini}" == cs-gemini ]]; then
  if [[ -z "${GCP_CREDENTIALS_FILE:-}" || ! -f "${GCP_CREDENTIALS_FILE}" ]]; then
    echo "LITELLM_CHAT_MODEL=cs-gemini needs GCP_CREDENTIALS_FILE in .env" >&2
    exit 1
  fi
  COMPOSE+=(-f docker-compose.litellm-gcp.yml)
fi

if [[ "${APP_CACHE_RUNBOOKS:-0}" == 1 || "${APP_CACHE_RUNBOOKS:-false}" == "true" ]]; then
  echo "Redis: runbook search cache (balance stays real-time)"
  COMPOSE+=(-f docker-compose.redis.yml)
fi

ACTION="${1:-up}"
case "$ACTION" in
  up)
    "${COMPOSE[@]}" up -d --build
    echo "Waiting for csagent..."
    for _ in $(seq 1 60); do
      if curl -sf "http://localhost:8080/api/models/active" >/dev/null 2>&1; then
        break
      fi
      sleep 3
    done
    cat <<EOF

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 csagent (Docker)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 UI:        http://localhost:8088
 API:       http://localhost:8080/api/models/active
 Loki:      ${LOKI_BASE_URL:-http://localhost:3100}  (Grafana: your desktop :3000, not started here)
 LiteLLM:   http://localhost:4000
 Postgres:  localhost:5433
 Cassandra: localhost:9042

 Logs:  docker compose -p csagent logs -f csagent
 Stop:  ./run-docker.sh down
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
EOF
    ;;
  down)
    "${COMPOSE[@]}" down
    ;;
  logs)
    "${COMPOSE[@]}" logs -f "${2:-csagent}"
    ;;
  ps)
    "${COMPOSE[@]}" ps
    ;;
  *)
    echo "Usage: ./run-docker.sh [up|down|logs|ps]" >&2
    exit 1
    ;;
esac