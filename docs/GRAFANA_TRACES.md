# Traces in Grafana (`Explore Traces`)

Alert email / **SMTP not configured** → [`GRAFANA_SMTP.md`](GRAFANA_SMTP.md) and [`config/grafana/README.md`](../config/grafana/README.md) (Gmail app password).

Grafana at **http://localhost:3000** is **not** in this repo. Traces land in **Tempo on the host**, then Grafana reads Tempo via a datasource.

## 1. Start Tempo on the host

Without Tempo, `csagent` logs:

`Failed to connect to host.minikube.internal:4318`

```bash
./setup-observability-pipeline.sh
# or only Tempo:
docker start csagent-tempo-host
# first time: see setup-observability-pipeline.sh (csagent-tempo-host + docker/tempo-local.yaml)
```

Check:

```bash
curl -s http://127.0.0.1:3200/ready    # must print: ready
curl -s 'http://127.0.0.1:3200/api/search?limit=3' | jq .
```

From Minikube, `csagent-config` must keep:

- `OTLP_TRACING_EXPORT_ENABLED=true`
- `OTLP_TRACING_ENDPOINT=http://host.minikube.internal:4318/v1/traces`

## 2. Add a Tempo datasource in Grafana

**Connections → Data sources → Add Tempo**

| Field | Value |
|--------|--------|
| URL | `http://localhost:3200` if Grafana runs on the Mac |
| URL | `http://host.docker.internal:3200` if Grafana runs in Docker |

**Save & test** (should succeed once Tempo is up).

Note the datasource **UID** (e.g. `tempo` or auto-generated). Explore Traces needs this; an empty `var-ds=` in the URL means **no datasource selected**.

Optional: link **Loki** on the same datasource page (Trace to logs) using your Loki URL `http://host.docker.internal:3100`.

## 3. Open Explore Traces

Use **Explore → Traces** (or `grafana-exploretraces-app`), pick your **Tempo** datasource in the top bar.

Example (replace `YOUR_TEMPO_DS_UID`):

```
http://localhost:3000/a/grafana-exploretraces-app/explore?from=now-30m&to=now&var-ds=YOUR_TEMPO_DS_UID
```

Filter by service: **`csagent`**.

Generate traffic:

```bash
kubectl -n csagent-local port-forward svc/csagent 8080:8080
curl -s http://localhost:8080/api/models/active
# or use the UI → /api/agent
```

## 4. Correlate with Loki (same request)

1. Copy **trace ID** from Tempo or HTTP response header **`X-Trace-Id`** from `/api/agent`.
2. **Explore → Loki**:

```logql
{job="csagent-demo"} |= "<traceId>"
```

## Troubleshooting

| Symptom | Fix |
|---------|-----|
| Empty Explore Traces, `var-ds=` empty | Add Tempo datasource; select it in the app |
| csagent `Failed to connect … :4318` | Start `csagent-tempo-host` on host |
| Tempo has traces, Grafana empty | Wrong Tempo URL in datasource (localhost vs host.docker.internal) |
| **Traces tab shows data, Breakdown → `empty ring`** | Old/minimal Tempo config without **metrics_generator** + `local-blocks`. Recreate container: `docker rm -f csagent-tempo-host` and re-run `./setup-observability-pipeline.sh` (uses `docker/tempo-local.yaml`) |
| Breakdown still empty after fix | Generate **new** traffic after Tempo restart; metrics start at processor enable time |
| Only `/api/models/active` spans | Normal for probes; run a chat via UI for longer traces + MCP children |

### Traces vs Breakdown

- **Traces** tab: search raw spans (works with minimal Tempo).
- **Breakdown / span rate** charts: need **TraceQL metrics** (`rate()`, etc.) → `metrics_generator` with **`local-blocks`** in `docker/tempo-local.yaml`.