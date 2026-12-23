#!/usr/bin/env node
/**
 * Payments MCP — get_player_balance + check_player_withdrawal via HTTP (separate base URLs).
 *
 * Env:
 *   MCP_BALANCE_API_URL     e.g. http://127.0.0.1:8080/api/dummy/player/balance
 *                           or http://balance.internal/players/{playerId}/balance
 *   MCP_WITHDRAWAL_API_URL  e.g. http://127.0.0.1:8080/api/dummy/player/withdrawal
 *   MCP_HTTP_PORT           default 3101 (--http mode for streamable-http client)
 */
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { StreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/streamableHttp.js";
import { createServer } from "node:http";
import { z } from "zod";
import {
  downstreamTraceparent,
  mergeTraceFields,
  runWithTraceFromHeaders,
} from "./trace.mjs";

const DEFAULT_BALANCE =
  process.env.MCP_BALANCE_API_URL ??
  "http://127.0.0.1:8080/api/dummy/player/balance";
const DEFAULT_WITHDRAWAL =
  process.env.MCP_WITHDRAWAL_API_URL ??
  "http://127.0.0.1:8080/api/dummy/player/withdrawal";

/** Stable prefix for Loki/Grafana: |= "payments-mcp tool" */
const LOG_PREFIX = "payments-mcp tool";

function logMcp(event, fields) {
  console.error(`${LOG_PREFIX} ${event} ${JSON.stringify(mergeTraceFields(fields))}`);
}

function buildUrl(template, playerId) {
  const id = playerId?.trim() || "default";
  if (template.includes("{playerId}")) {
    return template.replaceAll("{playerId}", encodeURIComponent(id));
  }
  const url = new URL(template);
  if (!url.searchParams.has("playerId")) {
    url.searchParams.set("playerId", id);
  }
  return url.toString();
}

async function fetchJson(url) {
  const started = Date.now();
  logMcp("http-request", { url });
  const headers = { Accept: "application/json" };
  const traceparent = downstreamTraceparent();
  if (traceparent) {
    headers.traceparent = traceparent;
  }
  const res = await fetch(url, { headers });
  const text = await res.text();
  logMcp("http-response", { url, status: res.status, ms: Date.now() - started, chars: text.length });
  if (!res.ok) {
    throw new Error(`HTTP ${res.status}: ${text.slice(0, 500)}`);
  }
  if (!text.trim()) {
    return null;
  }
  return JSON.parse(text);
}

function formatBalanceLine(body, playerId) {
  if (!body) {
    return `Player ${playerId} not found in balance service — do not report 0 USD.`;
  }
  const pid = body.playerId ?? playerId;
  const balance = body.balance ?? body.amount;
  const currency = body.currency ?? "USD";
  const source = body.source ?? "balance-api";
  if (balance === undefined || balance === null) {
    return `Player ${pid} not found in balance service — do not report 0 USD.`;
  }
  return `Player ${pid} balance: ${balance} ${currency} (from ${source} via mcp_get_player_balance).`;
}

function formatWithdrawalLine(body, playerId) {
  if (!body) {
    return `Withdrawal status for player ${playerId}: unknown (withdrawal API returned no data).`;
  }
  const pid = body.playerId ?? playerId;
  const eligible = body.eligible ?? body.canWithdraw ?? false;
  const reason = body.reason ?? body.message ?? (eligible ? "eligible" : "not eligible");
  const source = body.source ?? "withdrawal-api";
  return `Withdrawal for player ${pid}: ${eligible ? "eligible" : "not eligible"} — ${reason} (from ${source} via mcp_check_player_withdrawal).`;
}

function createPaymentsServer() {
  const server = new McpServer({
    name: "csagent-payments",
    version: "1.0.0",
  });

  server.tool(
    "get_player_balance",
    "Look up wallet balance from the balance HTTP API (not Postgres in-process). "
      + "Returns one plain line for the agent to relay verbatim.",
    { playerId: z.string().optional().describe("Player id; default if omitted") },
    async ({ playerId }) => {
      const id = playerId?.trim() || "default";
      const tool = "get_player_balance";
      const started = Date.now();
      logMcp("invoke", { tool, playerId: id });
      try {
        const url = buildUrl(DEFAULT_BALANCE, id);
        const body = await fetchJson(url);
        const text = formatBalanceLine(body, id);
        logMcp("complete", {
          tool,
          playerId: id,
          ms: Date.now() - started,
          preview: text.slice(0, 200),
        });
        return { content: [{ type: "text", text }] };
      } catch (err) {
        logMcp("error", { tool, playerId: id, ms: Date.now() - started, message: err.message });
        return {
          content: [
            {
              type: "text",
              text: `Balance lookup failed for player ${id}: ${err.message}`,
            },
          ],
          isError: true,
        };
      }
    }
  );

  server.tool(
    "check_player_withdrawal",
    "Check withdrawal eligibility from the withdrawal HTTP API (often a separate domain). "
      + "Returns one plain line.",
    { playerId: z.string().optional().describe("Player id; default if omitted") },
    async ({ playerId }) => {
      const id = playerId?.trim() || "default";
      const tool = "check_player_withdrawal";
      const started = Date.now();
      logMcp("invoke", { tool, playerId: id });
      try {
        const url = buildUrl(DEFAULT_WITHDRAWAL, id);
        const body = await fetchJson(url);
        const text = formatWithdrawalLine(body, id);
        logMcp("complete", {
          tool,
          playerId: id,
          ms: Date.now() - started,
          preview: text.slice(0, 200),
        });
        return { content: [{ type: "text", text }] };
      } catch (err) {
        logMcp("error", { tool, playerId: id, ms: Date.now() - started, message: err.message });
        return {
          content: [
            {
              type: "text",
              text: `Withdrawal check failed for player ${id}: ${err.message}`,
            },
          ],
          isError: true,
        };
      }
    }
  );

  return server;
}

async function main() {
  const httpMode = process.argv.includes("--http");

  if (httpMode) {
    const port = Number(process.env.MCP_HTTP_PORT ?? 3101);
    // Stateless: new server+transport per request — avoids "Server already initialized" when csagent restarts.
    const httpServer = createServer(async (req, res) => {
      await runWithTraceFromHeaders(req.headers, async () => {
        const mcpServer = createPaymentsServer();
        const transport = new StreamableHTTPServerTransport({
          sessionIdGenerator: undefined,
        });
        try {
          await mcpServer.connect(transport);
          await transport.handleRequest(req, res);
          res.on("close", () => {
            transport.close().catch(() => {});
            mcpServer.close().catch(() => {});
          });
        } catch (err) {
          logMcp("http-error", { message: err.message });
          if (!res.headersSent) {
            res.statusCode = 500;
            res.setHeader("Content-Type", "application/json");
            res.end(
              JSON.stringify({
                jsonrpc: "2.0",
                error: { code: -32603, message: "Internal server error" },
                id: null,
              })
            );
          }
        }
      });
    });
    httpServer.listen(port, () => {
      console.error(`payments-mcp streamable-http (stateless) on http://127.0.0.1:${port}/mcp`);
    });
    return;
  }

  const transport = new StdioServerTransport();
  await server.connect(transport);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});