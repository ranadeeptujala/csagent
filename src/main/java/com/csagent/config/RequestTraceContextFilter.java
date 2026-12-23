package com.csagent.config;

import java.io.IOException;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Adds agent {@code threadId} to MDC and echoes trace ids on HTTP responses for cross-service lookup.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RequestTraceContextFilter extends OncePerRequestFilter {

    public static final String MDC_AGENT_THREAD_ID = "agentThreadId";
    public static final String HEADER_AGENT_THREAD_ID = "X-Agent-Thread-Id";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";
    public static final String HEADER_SPAN_ID = "X-Span-Id";

    private final Tracer tracer;

    public RequestTraceContextFilter(Tracer tracer) {
        this.tracer = tracer;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String previousThreadId = MDC.get(MDC_AGENT_THREAD_ID);
        try {
            String threadId = request.getParameter("threadId");
            if (threadId == null || threadId.isBlank()) {
                threadId = request.getHeader(HEADER_AGENT_THREAD_ID);
            }
            if (threadId != null && !threadId.isBlank()) {
                MDC.put(MDC_AGENT_THREAD_ID, threadId.strip());
            }
            filterChain.doFilter(request, response);
            addTraceHeaders(response);
        }
        finally {
            if (previousThreadId != null) {
                MDC.put(MDC_AGENT_THREAD_ID, previousThreadId);
            }
            else {
                MDC.remove(MDC_AGENT_THREAD_ID);
            }
        }
    }

    private void addTraceHeaders(HttpServletResponse response) {
        Span span = tracer.currentSpan();
        if (span == null) {
            return;
        }
        if (!response.isCommitted()) {
            response.setHeader(HEADER_TRACE_ID, span.context().traceId());
            response.setHeader(HEADER_SPAN_ID, span.context().spanId());
        }
    }
}