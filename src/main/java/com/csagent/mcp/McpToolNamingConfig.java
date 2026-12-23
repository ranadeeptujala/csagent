package com.csagent.mcp;

import org.springframework.ai.mcp.McpConnectionInfo;
import org.springframework.ai.mcp.McpToolNamePrefixGenerator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import io.modelcontextprotocol.spec.McpSchema.Tool;

@Configuration
@ConditionalOnProperty(name = "spring.ai.mcp.client.enabled", havingValue = "true")
public class McpToolNamingConfig {

    @Bean
    McpToolNamePrefixGenerator mcpToolNamePrefixGenerator() {
        return (McpConnectionInfo connectionInfo, Tool tool) -> {
            String prefixed = "mcp_" + tool.name();
            org.slf4j.LoggerFactory.getLogger(McpToolNamingConfig.class)
                    .debug("MCP tool name map client={} tool={} → {}",
                            connectionInfo.clientInfo().name(), tool.name(), prefixed);
            return prefixed;
        };
    }
}