import crypto from "node:crypto";
import { AsyncLocalStorage } from "node:async_hooks";

/** @typedef {{ traceId?: string, spanId?: string, traceparent?: string }} TraceContext */

const traceStore = new AsyncLocalStorage();

export function getTraceContext() {
  return traceStore.getStore() ?? {};
}

export function runWithTraceFromHeaders(headers, fn) {
  const ctx = traceContextFromHeaders(headers);
  return traceStore.run(ctx, () => fn());
}

/**
 * @param {import("node:http").IncomingHttpHeaders} headers
 * @returns {TraceContext}
 */
export function traceContextFromHeaders(headers) {
  const raw =
    headers["traceparent"] ??
    headers["Traceparent"] ??
    headers["TRACEPARENT"];
  const traceparent = Array.isArray(raw) ? raw[0] : raw;
  const parsed = parseTraceparent(traceparent);
  if (!parsed) {
    return {};
  }
  return {
    traceId: parsed.traceId,
    spanId: parsed.spanId,
    traceparent: traceparent.trim(),
  };
}

export function mergeTraceFields(fields = {}) {
  const ctx = getTraceContext();
  const out = { ...fields };
  if (ctx.traceId) {
    out.traceId = ctx.traceId;
  }
  if (ctx.spanId) {
    out.spanId = ctx.spanId;
  }
  return out;
}

/**
 * Child W3C traceparent for downstream HTTP (same trace id, new span id).
 * @returns {string | undefined}
 */
export function downstreamTraceparent() {
  const ctx = getTraceContext();
  if (!ctx.traceId) {
    return undefined;
  }
  return formatTraceparent(ctx.traceId, randomSpanId(), "01");
}

function parseTraceparent(header) {
  if (!header || typeof header !== "string") {
    return null;
  }
  const m = /^00-([a-f0-9]{32})-([a-f0-9]{16})-([0-9a-f]{2})$/i.exec(header.trim());
  if (!m) {
    return null;
  }
  return { traceId: m[1].toLowerCase(), spanId: m[2].toLowerCase(), flags: m[3] };
}

function formatTraceparent(traceId, spanId, flags) {
  return `00-${traceId}-${spanId}-${flags}`;
}

function randomSpanId() {
  return crypto.randomBytes(8).toString("hex");
}