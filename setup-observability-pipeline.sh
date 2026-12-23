#!/usr/bin/env bash
# Host Loki + Fluent Bit DaemonSet → Loki. Configure Grafana Loki datasource yourself.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

LOKI_URL="${LOKI_BASE_URL:-http://localhost:3100}"
LOKI_URL="${LOKI_URL%/}"

docker_on_host() {
  if [[ -n "${DOCKER_HOST:-}" ]]; then
    DOCKER_HOST= docker "$@"
  else
    docker "$@"
  fi
}

echo "━━ 1/3 Loki on host (:3100) ━━"
if ! curl -sf "http://127.0.0.1:3100/ready" >/dev/null 2>&1; then
  if docker_on_host ps -a --format '{{.Names}}' | grep -qx csagent-loki-host; then
    docker_on_host start csagent-loki-host
  else
    docker_on_host run -d --name csagent-loki-host -p 3100:3100 grafana/loki:3.0.0 \
      -config.file=/etc/loki/local-config.yaml
  fi
  for _ in $(seq 1 45); do
    curl -sf "http://127.0.0.1:3100/ready" >/dev/null 2>&1 && break
    sleep 1
  done
fi
curl -sf "http://127.0.0.1:3100/ready" >/dev/null || { echo "Loki not up on :3100" >&2; exit 1; }
echo "Loki ready at ${LOKI_URL}"

echo ""
echo "━━ 2/3 Tempo on host (OTLP :4318 → Grafana Explore) ━━"
TEMPO_CFG="${ROOT}/docker/tempo-local.yaml"
if [[ ! -f "${TEMPO_CFG}" ]]; then
  echo "Missing ${TEMPO_CFG}" >&2
  exit 1
fi
if ! curl -sf "http://127.0.0.1:3200/ready" >/dev/null 2>&1; then
  if docker_on_host ps -a --format '{{.Names}}' | grep -qx csagent-tempo-host; then
    docker_on_host start csagent-tempo-host
  else
    docker_on_host run -d --name csagent-tempo-host \
      -p 3200:3200 -p 4317:4317 -p 4318:4318 -p 7946:7946 \
      -v "${TEMPO_CFG}:/etc/tempo.yaml:ro" \
      grafana/tempo:2.6.1 -config.file=/etc/tempo.yaml
  fi
  for _ in $(seq 1 45); do
    curl -sf "http://127.0.0.1:3200/ready" >/dev/null 2>&1 && break
    sleep 1
  done
fi
curl -sf "http://127.0.0.1:3200/ready" >/dev/null || { echo "Tempo not up on :3200 (OTLP HTTP :4318)" >&2; exit 1; }
echo "Tempo ready — OTLP http://127.0.0.1:4318/v1/traces (Minikube: host.minikube.internal:4318)"

echo ""
echo "━━ 3/3 Fluent Bit DaemonSet (Minikube) → Loki ━━"
if command -v kubectl >/dev/null && kubectl cluster-info >/dev/null 2>&1; then
  "${ROOT}/deploy-fluent-bit.sh"
else
  echo "kubectl not available — skip Fluent Bit." >&2
  exit 1
fi

cat <<EOF

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 Logs: csagent-local pods → Fluent Bit → Loki ${LOKI_URL}
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 Grafana (your install, not in cluster): http://localhost:3000/a/grafana
   Loki DS:  http://host.docker.internal:3100  (uid loki — for pod logs)
   Tempo DS: http://host.docker.internal:3200  (for csagent traces from OTLP)

 Loki Explore:
   {job="csagent-demo", kubernetes_namespace_name="csagent-local"}
   Or correlate by traceId: |= "<X-Trace-Id from /api/agent response>"

 Tempo: csagent sends spans to host.minikube.internal:4318 (see csagent-config OTLP_*)

 csagent: LOKI_BASE_URL + OTLP_TRACING_* in k8s/local/csagent-config.yaml
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
EOF