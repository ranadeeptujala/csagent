package com.csagent.config;

import java.net.URI;
import java.net.http.HttpRequest;

import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import io.modelcontextprotocol.client.transport.customizer.McpSyncHttpClientRequestCustomizer;
import io.modelcontextprotocol.common.McpTransportContext;

import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Injects W3C trace context (e.g. {@code traceparent}) on outbound MCP streamable-http calls.
 */
@Component
@ConditionalOnClass(McpSyncHttpClientRequestCustomizer.class)
@ConditionalOnProperty(name = "spring.ai.mcp.client.enabled", havingValue = "true")
public class TracingMcpHttpClientCustomizer implements McpSyncHttpClientRequestCustomizer {

    private final Tracer tracer;
    private final Propagator propagator;

    public TracingMcpHttpClientCustomizer(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    @Override
    public void customize(
            HttpRequest.Builder builder,
            String method,
            URI uri,
            String body,
            McpTransportContext context) {
        TraceContext traceContext = tracer.currentTraceContext().context();
        if (traceContext == null) {
            return;
        }
        propagator.inject(traceContext, builder, HttpRequest.Builder::header);
    }
}