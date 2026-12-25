# CS Agent (`csagent`)

This is a **sample project**, not a production original. It shows how a customer-support agent can be built with Spring Boot, LangGraph4j, and a small React UI. The sample ticket flow covers game disconnects, runbooks, player balance, and logs.

Use it to learn the moving parts. Do not treat it as the source system of record for a live support desk.

## Architecture

```mermaid
flowchart TB
  User[Support user / browser]

  subgraph Access["UI access"]
    UI[React UI]
    NGX[nginx]
  end

  subgraph App["Spring Boot csagent"]
    API[REST API]
    Agent[LangGraph4j agent]
    Guard[Guardrails + HITL]
    RAG[RAG ingest and search]
    Tools[Tools: runbooks, balance, logs, MCP]
  end

  subgraph Data["Data and cache"]
    PGV[(Postgres pgvector<br/>cs_rag)]
    PGB[(Postgres players<br/>checkpoints / HITL)]
    REDIS[(Redis runbook cache)]
    LOKI[(Loki logs)]
    S3[S3 runbooks]
  end

  subgraph LLM["Chat and embeddings"]
    LITELLM[LiteLLM :4000]
    BEDROCK[Amazon Bedrock]
    VERTEX[GCP Vertex]
  end

  subgraph Obs["Observability"]
    FB[Fluent Bit]
    GRAF[Your Grafana]
  end

  User --> NGX
  NGX -->|static| UI
  NGX -->|/api| API
  UI -->|chat / HITL| NGX
  API --> Agent
  Agent --> Guard
  Agent --> Tools
  Tools --> RAG
  RAG --> PGV
  RAG --> REDIS
  RAG --> S3
  Tools --> PGB
  Tools --> LOKI
  Agent -->|aws| BEDROCK
  Agent -->|google / aws-litellm| LITELLM
  RAG -->|Titan embed| BEDROCK
  RAG -->|Vertex embed| LITELLM
  LITELLM --> BEDROCK
  LITELLM --> VERTEX
  API --> FB
  FB --> LOKI
  LOKI --> GRAF
```

On Minikube, Helm deploys the API, nginx UI, Redis, and optional payments MCP. Postgres, LiteLLM, and Loki stay on the host. `aws` talks to Bedrock directly. `google` and `aws-litellm` go through LiteLLM.

## What this sample demonstrates

| Area | What you can see here |
|------|------------------------|
| **RAG** | Runbooks are ingested from classpath, PDF upload, or S3, embedded, and stored in **pgvector**. The agent searches them with `spring_search_runbooks`. RAG-only chat is also available at `/api/rag/chat`. |
| **MCP** | Balance and withdrawal can go through MCP-shaped tools (`mcp_get_player_balance`, `mcp_check_player_withdrawal`). Optional Spring MCP client wiring lives under `mcp-servers/` and the `mcp` profile. |
| **Guardrails** | The agent is limited to CS/game support. Off-topic questions are refused unless runbook or tool evidence is present. HITL can pause balance/log tools and the final reply. |
| **Observability** | Request traces, structured logs, Fluent Bit → Loki, and Grafana dashboards. See [docs/GRAFANA_TRACES.md](docs/GRAFANA_TRACES.md) and [k8s/observability/ARCHITECTURE.md](k8s/observability/ARCHITECTURE.md). |
| **Helm** | Minikube deploy uses Helm charts for the app, nginx UI, Redis, payments MCP, and Fluent Bit. See [helm/README.md](helm/README.md). |
| **LLM switch** | Chat can run on **Amazon Bedrock** or **GCP Vertex**. Set `APP_CHAT_PROVIDER` in `.env` and restart. |
| **LiteLLM** | Optional OpenAI-compatible gateway on `:4000`. Spring talks to LiteLLM; LiteLLM routes to Bedrock Claude or Vertex Gemini. |

### RAG

Support answers are grounded in indexed runbooks:

1. Ingest text/PDF/S3 documents.
2. Split, embed, and store chunks in Postgres + pgvector (`cs_rag`).
3. Retrieve similar chunks for the ticket.
4. Let the model answer from that context, or refuse if nothing useful was found.

Player balance is **never** cached. Runbook search can be cached in Redis when `APP_CACHE_RUNBOOKS=true`.

### MCP

The sample can call payment tools in two styles:

- **Spring AI `@Tool`**: `spring_get_player_balance`
- **MCP**: `mcp_get_player_balance` and `mcp_check_player_withdrawal`

Set `APP_BALANCE_TOOL=mcp` to use the MCP path. A remote payments MCP server is optional; the default sample keeps the tools in-process so HITL still works.

### Guardrails

The agent is instructed to stay in scope: disconnects, logs, wallet/balance, and billing runbooks. It should not invent policy or answer general trivia from model memory. After generation, strict grounding can replace an off-topic reply when no runbook/tool evidence is present.

Human review is optional:

| `hitl` | Behavior |
|--------|----------|
| `off` | Tools auto-run; reply returns immediately |
| `tools` | Pause before balance/log tools |
| `reply` | Pause so a human can edit the draft answer |
| `full` | Both tool approval and reply review |

### Observability

The sample is wired for local debugging:

- Micrometer/OpenTelemetry traces (`X-Trace-Id` on API responses)
- App logs on stdout
- On Minikube: Fluent Bit ships pod logs to Loki
- Grafana is **your** instance, pointed at Loki — this repo does not bundle Grafana

### Helm

For Kubernetes, Helm is the recommended install path:

```bash
./deploy-helm.sh
./port-forward-ui.sh   # http://127.0.0.1:8090/
```

Charts:

- [`helm/csagent`](helm/csagent) — API, UI, Redis, payments MCP, Ingress
- [`helm/fluent-bit`](helm/fluent-bit) — log shipping to host Loki

Raw YAML remains in [`k8s/local`](k8s/local/README.md) if you do not want Helm.

### LLM: Bedrock and GCP Vertex

The sample can switch the chat model without changing agent or UI code. Put the choice in `.env`:

| `APP_CHAT_PROVIDER` | Chat LLM | Typical path |
|---------------------|----------|--------------|
| `aws` | Amazon Bedrock (Nova Lite by default, or Claude via `BEDROCK_CHAT_MODEL`) | Spring → Bedrock directly |
| `aws-litellm` | Amazon Bedrock Claude | Spring → LiteLLM `:4000` → Bedrock |
| `google` | GCP Vertex Gemini | Spring → LiteLLM `:4000` → Vertex |

```bash
# Amazon Bedrock
APP_CHAT_PROVIDER=aws
# optional: BEDROCK_CHAT_MODEL=us.amazon.nova-lite-v1:0

# GCP Vertex (needs LiteLLM + GCP creds)
APP_CHAT_PROVIDER=google
LITELLM_CHAT_MODEL=cs-gemini
GCP_PROJECT_ID=your-gcp-project-id
GCP_CREDENTIALS_FILE=$HOME/.config/gcloud/application_default_credentials.json
```

Start LiteLLM before Vertex or `aws-litellm`:

```bash
./run-litellm.sh
```

RAG embeddings follow the same switch:

- `aws` / `aws-litellm` → Bedrock Titan, 1024-d table `runbook_chunks`
- `google` → Vertex `text-embedding-004` via LiteLLM, 768-d table `runbook_chunks_vertex`

Do not reuse one provider’s vectors for the other. Re-ingest or seed after switching. Check the active backend with `GET /api/models/active`.

On Minikube, Helm defaults to Vertex (`APP_CHAT_PROVIDER=google`). Override in `.env` before `./deploy-helm.sh`.

### LiteLLM

LiteLLM is the sample’s LLM gateway. The Spring app uses an OpenAI-compatible client pointed at `http://localhost:4000`. LiteLLM then calls Bedrock or Vertex using aliases in [`litellm_config.yaml`](litellm_config.yaml).

| Alias | Used for |
|-------|----------|
| `cs-claude` | Bedrock Claude chat (`LITELLM_CHAT_MODEL=cs-claude`) |
| `cs-gemini` | Vertex Gemini chat (`LITELLM_CHAT_MODEL=cs-gemini`) |
| `cs-vertex-embed` | Vertex RAG embeddings when `APP_CHAT_PROVIDER=google` |

```bash
# Start the proxy (loads .env; mounts GCP creds when LITELLM_CHAT_MODEL=cs-gemini)
./run-litellm.sh

curl -sf http://localhost:4000/health/liveliness
curl -sf http://localhost:8080/api/litellm-health
```

`aws` talks to Bedrock directly and does not need LiteLLM. `google` and `aws-litellm` do. Minikube pods reach the host proxy at `http://host.minikube.internal:4000`.

**End-to-end (requirements, NFRs, design, deployment URLs):** [docs/END_TO_END.md](docs/END_TO_END.md).

## Prerequisites

- Java 21+, Maven 3.9+
- Docker (Compose stack, LiteLLM proxy, optional Redis)
- Postgres with **pgvector** on host `:5433` (RAG `cs_rag` + player balances)
- Bedrock access: defaults are **Nova Lite** chat + **Titan Embed v2** (Amazon-only, no Cohere Marketplace). Override chat via `BEDROCK_CHAT_MODEL`. Avoid profile **`cohere-embed`** unless billing + Marketplace subscribe.
- `AWS_BEARER_TOKEN_BEDROCK` or IAM — see `bedrock-iam-policy.json` (foundation models **and** `inference-profile/*`; required for Sonnet 4.5)
- **`.env` is not in git.** Create it once: `cp .env.example .env` in the project root (`csagent/.env`). IntelliJ: set run configuration **Working directory** to `$PROJECT_DIR$` so `DotEnvEnvironmentPostProcessor` loads it.

### Startup fails: `Cohere` / `aws-marketplace:ViewSubscriptions` (403)

Spring creates the pgvector table at startup and **calls the embed model once** to learn vector dimensions.

1. **Bedrock console** → **Model access** → enable **Cohere Embed English v3** (and Claude 3.5 Sonnet v2).
2. Attach IAM policy in `bedrock-iam-policy.json` (Marketplace `ViewSubscriptions` / `Subscribe` on first enable).
3. Wait ~5 minutes and retry.
4. **Default is now Titan embed** (no Marketplace). To use Cohere after console + IAM fix:
   ```bash
   mvn spring-boot:run -Dspring-boot.run.arguments="--spring.profiles.active=cohere-embed"
   ```
   Re-ingest runbooks if you change embed model.

## Local run

### Docker (full stack)

```bash
cp .env.example .env
./run-docker.sh          # UI → http://localhost:8088
./run-docker.sh down
```

### Maven on host

```bash
cd csagent
cp .env.example .env   # set Bedrock API key
# Postgres on :5433 with database cs_rag (pgvector) — see below
set -a && source .env && set +a
mvn spring-boot:run
```

### Loki + your Grafana (disconnect logs tool)

This repo does **not** ship Grafana. Use your **desktop** Grafana (`http://localhost:3000`) with a **Loki** datasource pointing at `http://host.docker.internal:3100` (or your Loki URL). Optional sanity checks:

```bash
curl -sf http://localhost:3100/ready
```

In `.env`, set `LOKI_BASE_URL=http://localhost:3100` so `spring_query_grafana_logs` queries Loki directly (no bundled Grafana stack).

**Kubernetes (Minikube):**

| Deploy | Command |
|--------|---------|
| **Helm (recommended)** | `./deploy-helm.sh` — charts in [`helm/`](helm/README.md) |
| Raw YAML | `./deploy-minikube.sh` — same as `k8s/local/*.yaml` |

```bash
brew install helm    # once
cp .env.example .env
./deploy-helm.sh              # build images + helm upgrade csagent + fluent-bit
./deploy-helm.sh --skip-build --skip-deps   # reuse images, cluster only
./port-forward-ui.sh          # http://127.0.0.1:8090/
```

Logs: **Fluent Bit DaemonSet → Loki → your Grafana** (`./setup-observability-pipeline.sh` or included in `deploy-helm.sh`). Architecture: `k8s/observability/ARCHITECTURE.md`.

### Balance via MCP (optional)

Set **`APP_BALANCE_TOOL=mcp`** for **`mcp_get_player_balance`** / **`mcp_check_player_withdrawal`** (in-JVM; same player store as Postgres/API). Optional Spring MCP client + `mcp-servers/payments` for local protocol testing — see `mcp-servers/payments/README.md`. Default: **`spring_get_player_balance`**.

### Postgres player balances (optional)

`spring_get_player_balance` defaults to **HTTP dummy** (`/api/dummy/player/balance`). For real rows in Postgres:

```bash
docker start postgres-test   # or your Postgres already on host :5433
```

In `.env`:

```bash
APP_BALANCE_STORE=postgres
PLAYER_DB_URL=jdbc:postgresql://127.0.0.1:5433/test
PLAYER_DB_USER=postgres
PLAYER_DB_PASSWORD=postgres
```

On startup the app creates table `players` (`player_id`, `balance`) and seeds `deepu1` (150.50), `P-10001` (99). DB viewer: host `127.0.0.1`, port **5433**, db `test`, user `postgres`.

**RAG vectors (pgvector)** use a **separate** database (default `cs_rag`) on the same Postgres — image **`pgvector/pgvector:pg16`** on port **5433**:

```bash
psql -h 127.0.0.1 -p 5433 -U postgres -d postgres -c "CREATE DATABASE cs_rag;"
# extension is created by the app on startup; or: CREATE EXTENSION vector;
```

`.env`: `RAG_PG_URL=jdbc:postgresql://127.0.0.1:5433/cs_rag` (see `.env.example`).

### Chat provider switch (AWS vs Google)

Separate property files load by **`APP_CHAT_PROVIDER`** in `.env`. See [LLM: Bedrock and GCP Vertex](#llm-bedrock-and-gcp-vertex).

| `APP_CHAT_PROVIDER` | Spring profile | Chat | RAG embeddings |
|---------------------|----------------|------|----------------|
| `aws` (code default) | `application-aws.properties` | Bedrock direct (Nova/Claude) | Bedrock Titan, `runbook_chunks` |
| `google` | `application-google.properties` | Vertex Gemini via LiteLLM | Vertex embed via LiteLLM, `runbook_chunks_vertex` |
| `aws-litellm` | `application-aws-litellm.properties` | Bedrock Claude via LiteLLM | Bedrock Titan, `runbook_chunks` |

```bash
# Google Vertex
APP_CHAT_PROVIDER=google
./run-litellm.sh
mvn spring-boot:run

# AWS Bedrock only
APP_CHAT_PROVIDER=aws
mvn spring-boot:run
```

`GET /api/models/active` shows `chatProvider`, `aws`, or `google` blocks.

### LiteLLM (optional chat gateway)

Chat goes **OpenAI-compatible client → LiteLLM → Bedrock Claude or Vertex Gemini**. With `APP_CHAT_PROVIDER=google`, RAG embeddings also go through LiteLLM to Vertex.

```bash
cp .env.example .env   # Bedrock key for proxy + embed
docker compose -f docker-compose.litellm.yml up -d
curl http://localhost:4000/health/liveliness
set -a && source .env && set +a
mvn spring-boot:run
```

Or: `./run-litellm.sh` (starts proxy then Spring). Health: `GET /api/litellm-health`.

**IntelliJ (litellm):** Maven tool window → Profiles → check **`litellm`** → Reload; run config **Active profiles:** `litellm`. Without the Maven profile, Spring has no `ChatModel` bean for the proxy.

**Switch chat backend** (Spring + LangGraph unchanged — only the LiteLLM alias):

| `LITELLM_CHAT_MODEL` | Routes to |
|------------------------|-----------|
| `cs-claude` (default) | Bedrock Claude via LiteLLM |
| `cs-gemini` | Vertex Gemini via LiteLLM |

```bash
# Bedrock
LITELLM_CHAT_MODEL=cs-claude
./run-litellm.sh

# Vertex — set GCP_* and GCP_CREDENTIALS_FILE in .env first
LITELLM_CHAT_MODEL=cs-gemini
./run-litellm.sh   # mounts GCP creds via docker-compose.litellm-gcp.yml
```

Optional: `LITELLM_VERTEX_MODEL=vertex_ai/gemini-3.7-flash`. For `google`, embeddings use `cs-vertex-embed`. See `litellm_config.yaml`.

**Agent + MCP** (filesystem tools via `npx`; requires Node on the host):

```bash
set -a && source .env && set +a
mvn spring-boot:run -Dspring-boot.run.arguments="--spring.profiles.active=mcp"
```

Optional filesystem root (default: `~/Desktop/workspace/csagent`):

```bash
export MCP_FS_ROOT="$HOME/Desktop/workspace/csagent"
```

Stack catalog: **`GET /api/tools`** → `springAi` (tools, dependencies, RAG) + `mcp`.

Tool naming: **`spring_*`** (Spring AI `@Tool`) vs **`mcp_*`** (MCP client), e.g. `spring_search_runbooks`.

Maintain MCP servers in **`application-mcp.yml`** or **`mcp-servers.json`** — no Java changes.

```bash
curl http://localhost:8080/api/mcp/connections   # YAML/properties → JSON map
curl http://localhost:8080/api/mcp/status
curl http://localhost:8080/api/tools
```

## APIs

**RAG chat** (pgvector retrieve + chat model answer):

```bash
curl "http://localhost:8080/api/rag/chat?message=How%20do%20I%20handle%20a%20disconnect%3F"
```

**Agent** (runbook search tool + chat model). Prefer POST so long tickets are not sent as a query string:

```bash
curl -X POST http://localhost:8080/api/agent \
  -H 'Content-Type: application/json' \
  -d '{"message":"Player disconnected mid-match","threadId":"ticket-123","hitl":"off"}'
```

**Ingest PDF**:

```bash
curl -X POST http://localhost:8080/api/rag/ingest/pdf \
  -F "file=@runbook.pdf" -F "domain=game" -F "docType=runbook"
```

**Ingest all PDFs from S3** (set `app.s3.runbooks-bucket`):

```bash
curl -X POST "http://localhost:8080/api/rag/ingest/s3?docType=runbook"
```

S3 layout example: `s3://my-bucket/runbooks/game/disconnect-v3.pdf` → metadata `domain=game`.

## Human-in-the-loop (HITL)

LangGraph4j `approvalOn` pauses before **balance** and **Grafana** tools. Checkpoints and reply drafts are stored per `threadId` (Postgres by default).

| `?hitl=` | Behavior |
|----------|----------|
| `off` (default) | Auto-approve tools; immediate reply |
| `tools` | Pause for tool approval |
| `reply` | Pause for human review of final reply |
| `full` | Both |

Each **Reject** on tool or reply review re-runs the agent (reply reject nudges **spring_search_runbooks** again), up to **`app.agent.hitl.max-reject-retries`** (default **4**) per question.

```bash
curl -G "http://localhost:8080/api/agent" \
  --data-urlencode "message=What is my balance?" \
  --data-urlencode "hitl=full" \
  --data-urlencode "threadId=ticket-1"
```

Resume:

```bash
curl -X POST http://localhost:8080/api/agent/hitl/resume \
  -H 'Content-Type: application/json' \
  -d '{"threadId":"ticket-1","decision":"APPROVED","phase":"tool","message":"What is my balance?","hitlMode":"full"}'
```

UI (`ui/`, port 6789): set **HITL** on step 2; approve tools / edit reply on step 4.

## Configuration

See `src/main/resources/application.properties`. Host overrides: `RAG_PG_URL`, `PLAYER_DB_URL`, `LOKI_BASE_URL`, `APP_S3_RUNBOOKS_BUCKET`.