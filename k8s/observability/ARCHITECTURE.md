# Observability architecture (csagent)

**Logs in this repo:** Fluent Bit → **Loki** (your **Grafana** on the desktop is separate — not bundled here)  
**Not ELK:** no OpenTelemetry Collector, Elasticsearch, or Kibana on this path.

```mermaid
flowchart LR
  subgraph K8s["Minikube · csagent-local"]
    P1[csagent Pod]
    P2[nginx Pod]
    FB[Fluent Bit DaemonSet]
    P1 --> FB
    P2 --> FB
  end

  subgraph Host["Mac host Docker"]
    Loki[(Loki :3100)]
    Graf[Grafana :3000]
    Agent[csagent tool / Explore]
  end

  FB -->|HTTP push| Loki
  Loki --> Graf
  Loki --> Agent
```

| Your reference diagram (ELK) | **csagent local stack** |
|------------------------------|-------------------------|
| Fluent Bit DaemonSet | ✅ `k8s/observability/fluent-bit-*` |
| OpenTelemetry Collector | ❌ not used |
| Elasticsearch | ❌ → **Loki** (`csagent-loki-host`) |
| Kibana | ❌ → **Grafana Explore** (Loki datasource) |
| Prometheus → Grafana (metrics) | optional / not in repo |

## End-to-end flow

1. **Pods** write stdout/stderr (Spring, nginx).
2. **Fluent Bit** tails node logs, labels `job=csagent-demo`, pushes to `host.minikube.internal:3100`.
3. **Loki** stores streams (labels + log lines).
4. **Grafana** queries Loki (`http://host.docker.internal:3100` from Grafana container).
5. **csagent** uses `spring_query_grafana_logs` → `LOKI_BASE_URL`.

Fluent Bit tails `/var/log/containers/*_csagent-local_*.log` on the Minikube node (see `fluent-bit-config.yaml`). After deploy, logs stream continuously into Loki—no host sync script required.

## Setup

```bash
./setup-observability-pipeline.sh    # host Loki + Fluent Bit manifest
./deploy-helm.sh --skip-deps         # or Helm: helm/fluent-bit chart
```

## Grafana Explore (pod logs)

Datasource: **Loki** (uid `loki`), URL **`http://host.docker.internal:3100`**

```logql
{job="csagent-demo", service_name="csagent"}
```

Loki Explore app link (open in browser, not shell):

```text
http://localhost:3000/a/grafana-lokiexplore-app/explore?var-ds=loki&from=now-15m&to=now&var-primary_label=service_name%7C%3D%7Ccsagent
```

## LogQL for the agent

Same label family as Fluent Bit / demo push:

```logql
{job="csagent-demo"} |~ "disconnect" |~ "deepu1" |~ "2626"
```

See also `k8s/observability/README.md`.