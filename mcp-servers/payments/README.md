# Payments MCP (standalone)

HTTP-backed MCP server for **manual** testing (Cursor, MCP Inspector). **csagent** uses in-JVM `mcp_get_player_balance` / `mcp_check_player_withdrawal` when `APP_BALANCE_TOOL=mcp`; it does not require this process.

| MCP tool | HTTP env |
|----------|----------|
| `get_player_balance` | `MCP_BALANCE_API_URL` (default csagent `/api/player/balance` or dummy API) |
| `check_player_withdrawal` | `MCP_WITHDRAWAL_API_URL` |

URLs may use `?playerId=` or path `{playerId}`.

## Stdio

```bash
cd mcp-servers/payments && npm install
node index.mjs
```

## Streamable HTTP

```bash
MCP_BALANCE_API_URL=http://127.0.0.1:8080/api/player/balance \
MCP_WITHDRAWAL_API_URL=http://127.0.0.1:8080/api/player/withdrawal \
npm run start:http
```

Listens on `MCP_HTTP_PORT` (default 3101) at `/mcp`.

Tool calls log to stderr with prefix **`payments-mcp tool`** (Loki: `|= "payments-mcp tool"`).