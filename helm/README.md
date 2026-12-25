# Helm charts

| Chart | Namespace (default) | Contents |
|-------|---------------------|----------|
| `helm/csagent` | `csagent-local` | app, nginx UI, redis, payments-mcp, ConfigMap, Ingress |
| `helm/fluent-bit` | `observability` | DaemonSet → host Loki |

Same behavior as `k8s/local/*.yaml` and `kubectl apply`. **`./deploy-helm.sh`** is the one-command installer. **`./deploy-minikube.sh`** remains for raw YAML.

## Prerequisites

- Built images in Minikube: `./deploy-helm.sh` / `./deploy-minikube.sh` (or either with `--skip-build`)
- Secret `csagent-secrets` with at least `LITELLM_API_KEY`
- Host: Loki `:3100`, Postgres `:5433` (pgvector `cs_rag` + players), LiteLLM `:4000`

## Quick deploy

```bash
./deploy-helm.sh --skip-deps          # full build + helm
./deploy-helm.sh --skip-build --skip-deps   # reuse images
```

Requires `brew install helm`. Migrating from `kubectl apply`: charts use `--take-ownership`.

## csagent stack (manual)

```bash
helm upgrade --install csagent ./helm/csagent \
  -n csagent-local --create-namespace \
  -f helm/csagent/values-minikube.yaml

kubectl create secret generic csagent-secrets -n csagent-local \
  --from-literal=LITELLM_API_KEY=sk-litellm-local \
  --dry-run=client -o yaml | kubectl apply -f -
```

## Fluent Bit → Loki

```bash
helm upgrade --install fluent-bit ./helm/fluent-bit \
  -n observability --create-namespace \
  --set logNamespace=csagent-local
```

## Useful overrides

```bash
helm upgrade csagent ./helm/csagent -n csagent-local \
  --set csagent.replicas=1 \
  --set paymentsMcp.enabled=false \
  --set hostGateway=192.168.49.1
```

Dry-run:

```bash
helm template csagent ./helm/csagent -n csagent-local -f helm/csagent/values-minikube.yaml
```