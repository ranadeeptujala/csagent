package com.csagent.tools;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * Wraps {@link ToolCallback} beans (especially MCP) with invoke/result logging.
 */
public final class LoggingToolCallbacks {

    private static final Logger log = LoggerFactory.getLogger(LoggingToolCallbacks.class);

    private LoggingToolCallbacks() {
    }

    public static List<ToolCallback> wrapAll(ToolCallback[] callbacks, String source) {
        return Arrays.stream(callbacks).map(cb -> wrap(cb, source)).collect(Collectors.toList());
    }

    public static ToolCallback wrap(ToolCallback delegate, String source) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return delegate.getToolDefinition();
            }

            @Override
            public String call(String toolInput) {
                return invoke("call", toolInput, null);
            }

            @Override
            public String call(String toolInput, ToolContext toolContext) {
                return invoke("call+context", toolInput, toolContext);
            }

            private String invoke(String kind, String toolInput, ToolContext toolContext) {
                String name = delegate.getToolDefinition().name();
                long start = System.currentTimeMillis();
                log.info(
                        "Tool invoke [{}] source={} name={} traceId={} spanId={} agentThreadId={} input={}",
                        kind,
                        source,
                        name,
                        mdcOrDash("traceId"),
                        mdcOrDash("spanId"),
                        mdcOrDash("agentThreadId"),
                        preview(toolInput, 500));
                log.debug("Tool invoke detail name={} contextPresent={}", name, toolContext != null);
                try {
                    String result = toolContext != null
                            ? delegate.call(toolInput, toolContext)
                            : delegate.call(toolInput);
                    long elapsed = System.currentTimeMillis() - start;
                    log.info(
                            "Tool complete source={} name={} in {} ms — resultChars={}",
                            source,
                            name,
                            elapsed,
                            result != null ? result.length() : 0);
                    if (isMcpToolName(name) || "mcp".equals(source) || "mcp-api".equals(source)) {
                        log.info(
                                "MCP agent tool result source={} name={} in {} ms — {}",
                                source,
                                name,
                                elapsed,
                                preview(result, 500));
                    } else {
                        log.debug("Tool result name={} body={}", name, preview(result, 800));
                    }
                    return result;
                }
                catch (RuntimeException ex) {
                    log.warn(
                            "Tool failed source={} name={} after {} ms: {}",
                            source,
                            name,
                            System.currentTimeMillis() - start,
                            ex.toString());
                    throw ex;
                }
            }
        };
    }

    private static boolean isMcpToolName(String name) {
        return name != null && name.startsWith("mcp_");
    }

    private static String mdcOrDash(String key) {
        String value = MDC.get(key);
        return value != null && !value.isBlank() ? value : "-";
    }

    static String preview(String text, int max) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replaceAll("\\s+", " ").strip();
        if (oneLine.length() <= max) {
            return oneLine;
        }
        return oneLine.substring(0, max) + "…";
    }
}