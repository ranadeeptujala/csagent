# CS Agent (`csagent`)

Separate service for CS/IT: **S3 runbooks** → **Cohere embeddings** → **Cassandra** → **Claude** answers via RAG and LangGraph4j agent.

| Concern | Technology |
|---------|------------|
| Generation | Bedrock Claude **or** LiteLLM profile → same Claude via proxy |
| Embeddings (ingest + retrieve only) | Bedrock **Titan v2** by default; profile `cohere-embed` for Cohere v3 |
| Vector store | Cassandra 5.x (JVector ANN) |
| Runbook source | S3 PDFs + API upload |
| Agent | LangGraph4j + `searchRunbooks` tool |

Parent demo repo `aiaws` stays a Bedrock playground; **this project is production-shaped CS chatbot code**.

**End-to-end (requirements, NFRs, design, deployment URLs):** [docs/END_TO_END.md](docs/END_TO_END.md).

**GCP clone (Vertex AI):** [`../gcp-cs-agent-clone`](../gcp-cs-agent-clone) — Gemini + `text-embedding-005`.

## Prerequisites

- Java 21+, Maven 3.9+
- Docker (local Cassandra)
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
docker compose up -d
# wait until Cassandra is healthy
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

Separate property files load by **`APP_CHAT_PROVIDER`** in `.env`:

| `APP_CHAT_PROVIDER` | Spring profile | Backend |
|---------------------|----------------|---------|
| `aws` (default) | `application-aws.properties` | Bedrock direct (Nova/Claude) |
| `google` | `application-google.properties` | Vertex Gemini via LiteLLM |
| `aws-litellm` | `application-aws-litellm.properties` | Bedrock Claude via LiteLLM |

Embeddings always use **`application-embed-aws.properties`** (Bedrock Titan).

```bash
# Google Vertex
APP_CHAT_PROVIDER=google
mvn spring-boot:run

# AWS Bedrock only
APP_CHAT_PROVIDER=aws
mvn spring-boot:run
```

`GET /api/models/active` shows `chatProvider`, `aws`, or `google` blocks.

### LiteLLM (optional chat gateway)

Chat goes **OpenAI-compatible client → LiteLLM → Bedrock Claude or Vertex Gemini**; RAG **embeddings stay on Bedrock Titan**.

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

Optional: `LITELLM_VERTEX_MODEL=vertex_ai/gemini-2.5-flash`. Embeddings stay on Bedrock Titan. See `litellm_config.yaml`.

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

**RAG chat** (Cohere retrieve + Claude answer):

```bash
curl "http://localhost:8080/api/rag/chat?message=How%20do%20I%20handle%20a%20disconnect%3F"
```

**Agent** (runbook search tool + Claude):

```bash
curl "http://localhost:8080/api/agent?message=Player%20disconnected%20mid-match&threadId=ticket-123"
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

LangGraph4j `approvalOn` + `MemorySaver` checkpoints pause before **balance** and **Grafana** tools. Reply review stores a draft per `threadId`.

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

See `src/main/resources/application.properties`. Host overrides: `SPRING_CASSANDRA_CONTACT_POINTS`, `LOKI_BASE_URL`, `APP_S3_RUNBOOKS_BUCKET`.