# Fluent Bit → Loki → Grafana (+ Tempo traces)

**Grafana is not deployed in this cluster.** Use your install at **http://localhost:3000/a/grafana**. Grafana reads **Loki** (logs) and **Tempo** (traces) on the Mac host — not the Grafana UI port.

```
csagent-local pods (stdout) ──► Fluent Bit ──► Loki :3100 ──► Grafana Explore (Loki)
csagent OTLP spans ──────────────────────────► Tempo :4318 ──► Grafana Explore (Tempo)
```

```
csagent-local pods (stdout)
        ↓
  Fluent Bit (DaemonSet, observability ns)
        ↓
  Loki on host :3100  (container csagent-loki-host)
        ↓
  Grafana :3000/a/grafana  (Loki DS → http://host.docker.internal:3100)

csagent (OTLP_TRACING_*) → Tempo :4318 (csagent-tempo-host) → Grafana (Tempo DS → :3200)
```

## One-shot setup

```bash
./setup-observability-pipeline.sh
```

## Prerequisites

On the **host**: **Loki** `:3100` and **Tempo** OTLP `:4318` / query `:3200` (`./setup-observability-pipeline.sh` starts `csagent-loki-host` and `csagent-tempo-host`). In Grafana (`http://localhost:3000/a/grafana`): Loki DS `http://host.docker.internal:3100`, Tempo DS `http://host.docker.internal:3200`.

csagent pod config should keep `LOKI_BASE_URL=http://host.minikube.internal:3100` (see `k8s/local/csagent-config.yaml`).

Default LogQL uses `job="csagent-demo"` — Fluent Bit sets that label on every pushed stream.

**Minikube (Docker driver):** Fluent Bit DaemonSet only — tails `/var/log/containers/*_csagent-local_*.log` and pushes to host Loki.

## Deploy DaemonSet

```bash
kubectl apply -f k8s/observability/namespace.yaml
kubectl apply -f k8s/observability/fluent-bit-rbac.yaml
kubectl apply -f k8s/observability/fluent-bit-config.yaml
kubectl apply -f k8s/observability/fluent-bit-daemonset.yaml
kubectl -n observability rollout status daemonset/fluent-bit
```

Or from repo root:

```bash
./deploy-fluent-bit.sh
# or: ./deploy-helm.sh --skip-build --skip-deps   (includes fluent-bit chart)
# or: helm upgrade --install fluent-bit ./helm/fluent-bit -n observability --set logNamespace=csagent-local
```

## Verify

```bash
kubectl -n observability logs daemonset/fluent-bit --tail=20
curl -G "http://localhost:3100/loki/api/v1/query_range" \
  --data-urlencode 'query={job="csagent-demo"}' --data-urlencode 'limit=5'
```

In Grafana (http://localhost:3000/a/grafana): **Explore → Loki** (time range **Last 15m** or wider). Fluent Bit streams `csagent-local` pod logs continuously. If Explore is empty, redeploy: `./deploy-fluent-bit.sh`.

**Explore Traces empty?** Tempo must run on the host (`./setup-observability-pipeline.sh`). Add a **Tempo** datasource (`http://localhost:3200` or `http://host.docker.internal:3200`) and select it in the app (`var-ds=` must not be empty). See `docs/GRAFANA_TRACES.md`.

```logql
{job="csagent-demo", kubernetes_namespace_name="csagent-local"}
{job="csagent-demo", service_name="csagent"} |= "Redis runbook cache"
```

## Linux Minikube

If `host.minikube.internal` fails, edit `fluent-bit-config` `LOKI_HOST` to your docker bridge (often `192.168.49.1`).

## Production

Run Loki in-cluster or use Grafana Cloud; point `LOKI_HOST` at that endpoint and add TLS/auth on the Fluent Bit `loki` output as needed.