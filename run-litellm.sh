#!/usr/bin/env bash
# Start LiteLLM proxy (optional: run mvn spring-boot:run separately).
set -euo pipefail
cd "$(dirname "$0")"

if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi

export LITELLM_API_KEY="${LITELLM_API_KEY:-sk-litellm-local}"
export LITELLM_CHAT_MODEL="${LITELLM_CHAT_MODEL:-cs-claude}"

COMPOSE=(docker compose -f docker-compose.litellm.yml)
if [[ "${LITELLM_CHAT_MODEL}" == cs-gemini ]]; then
  if [[ -z "${GCP_CREDENTIALS_FILE:-}" || ! -f "${GCP_CREDENTIALS_FILE}" ]]; then
    echo "LITELLM_CHAT_MODEL=cs-gemini requires GCP_CREDENTIALS_FILE pointing to a readable JSON key/ADC file." >&2
    exit 1
  fi
  if [[ -z "${GCP_PROJECT_ID:-}" ]]; then
    echo "LITELLM_CHAT_MODEL=cs-gemini requires GCP_PROJECT_ID in .env" >&2
    exit 1
  fi
  COMPOSE+=(-f docker-compose.litellm-gcp.yml)
  echo "LiteLLM chat backend: Vertex (${LITELLM_VERTEX_MODEL:-vertex_ai/gemini-2.5-flash}) via alias cs-gemini"
else
  echo "LiteLLM chat backend: Bedrock via alias ${LITELLM_CHAT_MODEL}"
fi

"${COMPOSE[@]}" up -d --force-recreate
echo "LiteLLM models: cs-claude, cs-gemini, cs-vertex-embed (RAG)"
echo "Waiting for LiteLLM on :4000..."
for _ in $(seq 1 30); do
  if curl -sf "http://localhost:4000/health/liveliness" >/dev/null; then
  break
  fi
  sleep 1
done

# Uncomment to start csagent after LiteLLM:
# mvn spring-boot:run