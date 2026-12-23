package com.csagent.config;

import io.modelcontextprotocol.client.transport.customizer.McpAsyncHttpClientRequestCustomizer;
import io.modelcontextprotocol.client.transport.customizer.McpSyncHttpClientRequestCustomizer;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnClass(McpAsyncHttpClientRequestCustomizer.class)
@ConditionalOnProperty(name = "spring.ai.mcp.client.enabled", havingValue = "true")
public class TracingMcpAsyncHttpClientConfiguration {

    @Bean
    @ConditionalOnBean(McpSyncHttpClientRequestCustomizer.class)
    McpAsyncHttpClientRequestCustomizer tracingMcpAsyncHttpClientCustomizer(
            McpSyncHttpClientRequestCustomizer syncCustomizer) {
        return McpAsyncHttpClientRequestCustomizer.fromSync(syncCustomizer);
    }
}