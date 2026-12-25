# CS Agent — end-to-end (requirements, NFRs, design, deployment)

Single reference for what the system does, how it is built, and how to reach it locally (Docker + Minikube on Mac).

---

## 1. Purpose and scope

**csagent** is a customer-support agent for game/CS tickets: grounded answers from **runbooks (RAG)**, **disconnect logs (Loki)**, **player balance (Postgres)**, with optional **human-in-the-loop (HITL)** before sensitive tools.

**In scope (this repo):** Spring Boot API, LangGraph4j agent, React UI, Minikube manifests, Loki pipeline scripts, host-side deps (Postgres pgvector, LiteLLM, desktop Grafana).

**Out of scope:** Bundled Grafana; ELK.

---

## 2. Functional requirements

| ID | Requirement |
|----|-------------|
| FR-1 | **RAG:** Ingest runbooks (classpath, PDF upload, S3); embed + store in **Postgres pgvector**; search via `spring_search_runbooks`. |
| FR-2 | **Agent:** Multi-tool LangGraph flow — runbooks, balance, Loki logs — with guardrails (no invented policy). |
| FR-3 | **Chat providers:** `APP_CHAT_PROVIDER` = `google` (Vertex via LiteLLM), `aws`, or `aws-litellm`. |
| FR-4 | **Balance:** `spring_get_player_balance` from **Postgres** (`APP_BALANCE_STORE=postgres`); never cached. |
| FR-5 | **Logs tool:** `spring_query_grafana_logs` against **Loki** (`LOKI_BASE_URL`). |
| FR-6 | **HITL:** Optional pause before balance/logs tools and/or final reply (`?hitl=off\|tools\|reply\|full`); resume via `POST /api/agent/hitl/resume`. |
| FR-7 | **UI:** Questionnaire + agent chat; same-origin `/api/*` through nginx. |
| FR-8 | **Runbook cache:** When `APP_CACHE_RUNBOOKS=true`, Redis caches **runbook search only** (not balance). |
| FR-9 | **Logs:** Fluent Bit DaemonSet ships pod stdout to Loki (`job=csagent-demo`); Grafana queries Loki only. |

---

## 3. Non-functional requirements (NFRs)

| ID | NFR | Target / notes |
|----|-----|----------------|
| NFR-1 | **Availability (local)** | RollingUpdate deployments; 2× `csagent` replicas in `csagent-local`. |
| NFR-2 | **Latency — balance** | Real-time DB read; no Redis cache. |
| NFR-3 | **Latency — runbooks** | Redis TTL default **600s** when cache on; log prefix `Redis runbook cache` (HIT/MISS/STORE). |
| NFR-4 | **Observability** | Logs: stdout → Fluent Bit → Loki (`job=csagent-demo`); redeploy `./deploy-fluent-bit.sh` if shipping stops. |
| NFR-5 | **Grafana** | **User-owned** desktop instance `:3000`; Loki DS `http://host.docker.internal:3100`, uid `loki`. |
| NFR-6 | **Security** | Secrets in `.env` / K8s `csagent-secrets`; not committed. HITL for high-risk tools. |
| NFR-7 | **Scalability (local)** | Stateless API; Redis in-cluster; Postgres pgvector + players on host. |
| NFR-8 | **Deploy** | `RollingUpdate`, `maxSurge` / `maxUnavailable` 25%. |
| NFR-9 | **Access (Mac Minikube)** | Browser cannot reach pod IPs; requires **port-forward**, **local-gateway (:8090)**, or **`minikube tunnel`** (:80). |

---

## 4. Logical design

```mermaid
flowchart TB
  subgraph Client["Browser"]
    UI[React UI]
  end

  subgraph Edge["Access layer"]
    GW[local-gateway :8090]
    PF[port-forward-ui :8090]
    ING[Ingress :80 + tunnel]
  end

  subgraph K8s["Namespace csagent-local"]
    NGX[csagent-nginx]
    APP[csagent Spring Boot]
    REDIS[(redis:6379)]
  end

  subgraph Host["Host services"]
    PGR[(Postgres players :5433)]
    PGV[(Postgres pgvector cs_rag)]
    LLM[LiteLLM :4000]
    LOKI[(Loki :3100)]
    GRAF[Grafana :3000]
  end

  UI --> GW & PF & ING
  GW & PF & ING --> NGX
  NGX -->|/api/| APP
  NGX -->|/| UI static
  APP --> REDIS
  APP --> PGR
  APP --> PGV
  APP --> LLM
  APP --> LOKI
  APP -.-> GRAF
  LOKI --> GRAF
```

### Data stores

| Store | Use |
|-------|-----|
| **Postgres pgvector** (`cs_rag`) | Runbook vectors (`runbook_chunks` / `runbook_chunks_vertex` per profile). |
| **Postgres** (`test` or `PLAYER_DB_URL`) | Player balance, optional LangGraph checkpoints (`APP_CHECKPOINT_STORE=postgres`). |
| **Redis** | Runbook search cache only (`cache` name `runbooks`). |
| **Loki** | Session/disconnect log lines for tools + Explore. |

### Agent tools (Spring AI)

| Tool | Backend |
|------|---------|
| `spring_search_runbooks` | Postgres pgvector + Redis cache |
| `spring_get_player_balance` | Postgres |
| `spring_query_grafana_logs` | Loki / Grafana API |

---

## 5. Deployment topology (Minikube local)

| Component | K8s object | Image / host |
|-----------|------------|--------------|
| API | `Deployment/csagent` (2 replicas) | `csagent:local` |
| UI + `/api` proxy | `Deployment/csagent-nginx` | `csagent-ui-nginx:local` |
| Runbook cache | `Deployment/redis`, `Service/redis` | `redis:7-alpine` |
| Ingress | `Ingress/csagent` | nginx ingress class |
| Log ship | `DaemonSet/fluent-bit` (`observability`) | → `host.minikube.internal:3100` |

**Host (not in cluster):** Postgres `:5433` (pgvector + players), LiteLLM `:4000`, Loki `csagent-loki-host` `:3100`, Grafana `:3000`.

**Deploy:**

```bash
# Helm (recommended) — helm/csagent + helm/fluent-bit
./deploy-helm.sh
./deploy-helm.sh --skip-build --skip-deps

# Raw YAML (equivalent)
./deploy-minikube.sh
./deploy-minikube.sh --skip-deps
```

See [`helm/README.md`](../helm/README.md) for values, `helm template`, and overrides.

---

## 6. URLs and access (Mac Minikube)

Use **`http://`** only (not https).

### Recommended — port-forward UI (stable)

```bash
./port-forward-ui.sh
```

| What | URL |
|------|-----|
| **UI + API** | http://127.0.0.1:8090/ |
| **Same, nip.io** | http://csagent.127.0.0.1.nip.io:8090/ |
| **API probe** | http://127.0.0.1:8090/api/models/active |

Keep the terminal open while testing.

### Alternative — local gateway (Docker nginx on 8090)

```bash
./local-gateway.sh start
```

| What | URL |
|------|-----|
| **UI** | http://csagent.127.0.0.1.nip.io:8090/ |
| **API host** | http://api.csagent.127.0.0.1.nip.io:8090/api/ |

After every **`deploy-minikube.sh`** or **`deploy-helm.sh`**, restart gateway or port-forward (502 = bridge down).

### Ingress — port 80 (no `:8090`)

```bash
sudo minikube tunnel   # leave running
```

| Host | URL |
|------|-----|
| UI (nip.io) | http://csagent.127.0.0.1.nip.io/ |
| API host | http://api.csagent.127.0.0.1.nip.io/api/models/active |

Optional `/etc/hosts`:

```text
127.0.0.1  csagent.local api.csagent.local
```

→ http://csagent.local:8090/ (with gateway) or http://csagent.local/ (with tunnel).

### Kubernetes services (debug)

| Service | NodePort | Port-forward example |
|---------|----------|----------------------|
| `csagent-nginx` | 30088 | `kubectl -n csagent-local port-forward svc/csagent-nginx 8088:80` |
| `csagent` | 30080 | `kubectl -n csagent-local port-forward svc/csagent 8080:8080` |

### Docker Compose (no K8s)

| What | URL |
|------|-----|
| Stack via `run-docker.sh` | http://localhost:8088 (see script output) |
| Actuator / API direct | http://localhost:8080/api/models/active |

---

## 7. Observability URLs

| Component | URL | Notes |
|-----------|-----|--------|
| **Loki** | http://localhost:3100/ready | Container `csagent-loki-host` |
| **Grafana** | http://localhost:3000 | Your install; DS → `host.docker.internal:3100` |
| **Explore (Loki)** | http://localhost:3000/explore?orgId=1 | Query `{job="csagent-demo"}` |
**LogQL (app + Redis):**

```logql
{job="csagent-demo", service_name="csagent"}
{job="csagent-demo", service_name="csagent"} |= "Redis runbook cache"
```

**Grafana empty:** check Fluent Bit `kubectl -n observability logs -l app.kubernetes.io/name=fluent-bit` and `./deploy-fluent-bit.sh`.

---

## 8. Configuration checklist (`.env` / `csagent-config`)

| Variable | Purpose |
|----------|---------|
| `APP_CHAT_PROVIDER` | `google` / `aws` / `aws-litellm` |
| `LITELLM_BASE_URL` | Host `http://host.minikube.internal:4000` in K8s |
| `PLAYER_DB_*` / `APP_BALANCE_STORE` | Postgres balance |
| `LOKI_BASE_URL` | Agent log tool (`host.minikube.internal:3100` in K8s) |
| `APP_CACHE_RUNBOOKS` | `true` + `REDIS_HOST=redis` in cluster |

---

## 9. Operations quick reference

```bash
helm list -A
kubectl get pods -n csagent-local
kubectl logs -n csagent-local -l app=csagent -f
./deploy-helm.sh --skip-build --skip-deps    # upgrade release
./deploy-fluent-bit.sh                       # or helm upgrade fluent-bit
kubectl exec -n csagent-local deploy/redis -- redis-cli ping
```

---

## 10. Related docs

| Doc | Content |
|-----|---------|
| [README.md](../README.md) | Maven, APIs, HITL, Bedrock |
| [helm/README.md](../helm/README.md) | Helm charts, values, `deploy-helm.sh` |
| [k8s/local/README.md](../k8s/local/README.md) | Image build, secrets, kubectl path |
| [k8s/observability/ARCHITECTURE.md](../k8s/observability/ARCHITECTURE.md) | PLG log pipeline |
| [ui/README.md](../ui/README.md) | UI dev server |