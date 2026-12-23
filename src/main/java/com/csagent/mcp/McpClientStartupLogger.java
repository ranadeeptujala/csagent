package com.csagent.mcp;

import java.util.Arrays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "spring.ai.mcp.client.enabled", havingValue = "true")
public class McpClientStartupLogger implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(McpClientStartupLogger.class);

    private final ObjectProvider<SyncMcpToolCallbackProvider> mcpTools;
    private final Environment environment;

    public McpClientStartupLogger(ObjectProvider<SyncMcpToolCallbackProvider> mcpTools, Environment environment) {
        this.mcpTools = mcpTools;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean enabled = environment.getProperty("spring.ai.mcp.client.enabled", Boolean.class, false);
        log.info("MCP client startup: enabled={}", enabled);
        var provider = mcpTools.getIfAvailable();
        if (provider == null) {
            log.warn("MCP client enabled but SyncMcpToolCallbackProvider bean is missing — check stdio config / npx");
            return;
        }
        ToolCallback[] callbacks = provider.getToolCallbacks();
        log.info("MCP client startup: {} tool callbacks registered", callbacks.length);
        for (ToolCallback callback : callbacks) {
            ToolDefinition def = callback.getToolDefinition();
            log.info("MCP tool registered: name={} description={}",
                    def.name(),
                    LoggingMcpPreview.preview(def.description(), 120));
            log.debug("MCP tool full description name={}: {}", def.name(), def.description());
        }
        if (callbacks.length == 0) {
            log.warn("MCP client active but zero tools — verify npx filesystem server and MCP_FS_ROOT");
        }
        log.debug(
                "MCP stdio filesystem command=npx args={}",
                Arrays.toString(environment.getProperty(
                        "spring.ai.mcp.client.stdio.connections.filesystem.args",
                        String[].class,
                        new String[0])));
    }

    static final class LoggingMcpPreview {
        private LoggingMcpPreview() {
        }

        static String preview(String text, int max) {
            if (text == null) {
                return "";
            }
            return text.length() <= max ? text : text.substring(0, max) + "…";
        }
    }
}