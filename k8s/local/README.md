# csagent on local Kubernetes (Minikube / kind / Docker Desktop)

The app image is **stateless**; Cassandra, Postgres, and LiteLLM are easiest to run **on the host** via Docker Compose, then point the pod at them with `host.*.internal` DNS.

## Quick deploy (Minikube)

### Helm (recommended)

Requires [Helm](https://helm.sh) (`brew install helm`). Charts: [`helm/csagent`](../../helm/csagent), [`helm/fluent-bit`](../../helm/fluent-bit). Full reference: [`helm/README.md`](../../helm/README.md).

```bash
./deploy-helm.sh
# --skip-build, --skip-deps, --skip-fluent-bit

helm list -A
helm get values csagent -n csagent-local
```

Migrating from plain `kubectl apply`: `deploy-helm.sh` uses `--take-ownership`. If Ingress install fails, `kubectl -n csagent-local delete ingress csagent` and re-run.

### Raw manifests

```bash
./deploy-minikube.sh
# Options: --skip-build, --skip-deps, --skip-minikube-start
```

### Stop / access

```bash
./stop-csagent.sh              # default: stop :8090 access + scale workloads to 0
./stop-csagent.sh --access-only   # port-forward/gateway only
./stop-csagent.sh --delete        # remove csagent-local namespace
./stop-csagent.sh --minikube      # also minikube stop
```

The script enables **Ingress** and prints internal hosts:

| Host | Serves |
|------|--------|
| `http://csagent.local` | UI (nginx) + `/api` |
| `http://api.csagent.local` | Spring Boot API direct |

**Important (Minikube docker on Mac/Windows):** the node IP is **not** reachable on port 80. Use:

```bash
sudo sh -c 'echo "127.0.0.1  csagent.local api.csagent.local" >> /etc/hosts'
./local-gateway.sh start
# or ./port-forward-ui.sh
# open http://csagent.127.0.0.1.nip.io:8090/
```

For **port 80** without `:8090`, run `sudo minikube tunnel` in another terminal, then use `http://csagent.local`.

Full URL matrix: [docs/END_TO_END.md](../../docs/END_TO_END.md).

Override hosts with `CSAGENT_UI_HOST` / `CSAGENT_API_HOST`; port with `CSAGENT_LOCAL_PORT`.

## 1. Dependencies on the host

```bash
cd /path/to/csagent
docker compose up -d                          # Cassandra :9042
docker start postgres-test   # or your Postgres on host :5433
./run-litellm.sh                                # LiteLLM :4000 (google/aws-litellm)
```

## 2. Build and load the image

**Minikube** (use Minikube’s Docker daemon so you don’t push to a registry):

```bash
eval $(minikube docker-env)
docker build -t csagent:local .
docker build -f docker/Dockerfile.nginx -t csagent-ui-nginx:local .
```

**Docker Desktop Kubernetes** — build locally; the cluster uses your Docker images:

```bash
docker build -t csagent:local .
docker build -f docker/Dockerfile.nginx -t csagent-ui-nginx:local .
```

**kind**:

```bash
docker build -t csagent:local .
docker build -f docker/Dockerfile.nginx -t csagent-ui-nginx:local .
kind load docker-image csagent:local
kind load docker-image csagent-ui-nginx:local
```

## 3. Secrets and config

```bash
kubectl apply -f k8s/local/namespace.yaml
kubectl apply -f k8s/local/csagent-config.yaml
# Copy secret template and fill in (never commit real values):
kubectl create secret generic csagent-secrets \
  --namespace=csagent-local \
  --from-literal=APP_CHAT_PROVIDER=google \
  --from-literal=LITELLM_API_KEY=sk-litellm-local \
  --dry-run=client -o yaml | kubectl apply -f -
```

For **Bedrock** mode add `AWS_BEARER_TOKEN_BEDROCK` to the secret. For **Vertex via LiteLLM**, only LiteLLM needs GCP creds (on the host), not the pod.

## 4. Deploy

```bash
kubectl apply -f k8s/local/csagent-deployment.yaml
kubectl apply -f k8s/local/nginx-deployment.yaml
kubectl -n csagent-local rollout status deployment/csagent
kubectl -n csagent-local rollout status deployment/csagent-nginx
```

## 5. Open the app

**Nginx (UI + `/api` proxy)** — use this as the single front door:

```bash
minikube service csagent-nginx -n csagent-local --url   # usually :30088
# Browser → http://<node-ip>:30088  (UI at /, API at /api/*)
```

Port-forward:

```bash
kubectl -n csagent-local port-forward svc/csagent-nginx 8088:80
# open http://localhost:8088
```

Direct API (NodePort **30080** or port-forward):

```bash
open "http://$(minikube ip):30080/api/models/active"
kubectl -n csagent-local port-forward svc/csagent 8080:8080   # → http://localhost:8080
```

## Docker Compose nginx (no Kubernetes)

With **csagent on the host** (`mvn spring-boot:run`):

```bash
docker compose -f docker-compose.nginx.yml build
docker compose -f docker-compose.nginx.yml up -d
# open http://localhost:8088
```

## Distributed tracing (traceId / spanId)

- **csagent** logs: `[traceId,spanId,agentThreadId]` on every line (`logback-spring.xml`). HTTP responses include `X-Trace-Id` and `X-Span-Id`.
- **MCP:** Spring injects W3C `traceparent` on streamable-http calls; **payments-mcp** logs `traceId`/`spanId` on `payments-mcp tool` lines and forwards `traceparent` to the balance HTTP API.
- **Loki:** correlate one request across pods, e.g. `{job="csagent-demo"} |= "<traceId from X-Trace-Id>"`.
- **Grafana (outside cluster):** http://localhost:3000/a/grafana — add **Loki** (`http://host.docker.internal:3100`) and **Tempo** (`http://host.docker.internal:3200`) datasources. Start host backends: `./setup-observability-pipeline.sh` (Loki + Tempo + Fluent Bit).
- **Tempo OTLP:** `OTLP_TRACING_EXPORT_ENABLED=true` → `host.minikube.internal:4318/v1/traces`. In Tempo Explore, open a trace; use **Related logs** (Loki) when datasources are linked.

## Notes

- **MCP:** `SPRING_AI_MCP_CLIENT_ENABLED=true`, profile `mcp-k8s`, `payments-mcp` pod. Agent HITL uses in-JVM `mcp_*` tools; MCP client connects to payments over streamable HTTP. `csagent` replicas **1** (dual-pod MCP init race).
- **Helm values:** `helm/csagent/values.yaml` and `values-minikube.yaml`; override with `--set hostGateway=...`, `config.*`, `paymentsMcp.enabled=false`.
- **RAG (pgvector)**: `RAG_PG_URL` → `host.minikube.internal:5433/cs_rag` (pgvector image on host); google profile table `runbook_chunks_vertex` (768-d).