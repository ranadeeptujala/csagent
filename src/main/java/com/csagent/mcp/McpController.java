package com.csagent.mcp;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.csagent.tools.LoggingToolCallbacks;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/mcp")
public class McpController {

    private static final Logger log = LoggerFactory.getLogger(McpController.class);

    private final ObjectProvider<SyncMcpToolCallbackProvider> mcpTools;

    private final McpConnectionsJsonService connectionsJson;

    private final ObjectMapper objectMapper;

    @Value("${spring.ai.mcp.client.enabled:false}")
    private boolean mcpClientEnabled;

    public McpController(
            ObjectProvider<SyncMcpToolCallbackProvider> mcpTools,
            McpConnectionsJsonService connectionsJson,
            ObjectMapper objectMapper) {
        this.mcpTools = mcpTools;
        this.connectionsJson = connectionsJson;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/connections")
    public Map<String, Object> connections() {
        return connectionsJson.toJsonMap();
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        log.debug("MCP status API called");
        var provider = mcpTools.getIfAvailable();
        ToolCallback[] callbacks = provider != null ? provider.getToolCallbacks() : new ToolCallback[0];

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("clientEnabled", mcpClientEnabled);
        body.put("toolsRegistered", callbacks.length);
        body.put("providerActive", provider != null);
        return body;
    }

    /**
     * Invoke a registered MCP client tool (HTTP round-trip to payments-mcp when configured).
     */
    @PostMapping("/invoke")
    public Map<String, Object> invoke(@RequestBody McpInvokeRequest request) throws JsonProcessingException {
        if (!mcpClientEnabled) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "MCP client disabled");
        }
        var provider = mcpTools.getIfAvailable();
        if (provider == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "MCP provider not active");
        }
        String toolName = request.toolName() == null ? "" : request.toolName().strip();
        ToolCallback callback = Arrays.stream(provider.getToolCallbacks())
                .filter(cb -> cb.getToolDefinition().name().equals(toolName))
                .findFirst()
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Unknown MCP tool: " + toolName));
        Map<String, Object> args = request.arguments() != null ? request.arguments() : Map.of();
        String input = objectMapper.writeValueAsString(args);
        log.info("MCP invoke API: tool={} input={}", toolName, input);
        ToolCallback logging = LoggingToolCallbacks.wrap(callback, "mcp-api");
        String result = logging.call(input);
        return Map.of("toolName", toolName, "arguments", args, "result", result != null ? result : "");
    }

    @GetMapping("/tools")
    public List<Map<String, String>> tools() {
        var provider = mcpTools.getIfAvailable();
        if (provider == null) {
            return List.of();
        }

        return Arrays.stream(provider.getToolCallbacks())
                .map(McpController::toToolSummary)
                .collect(Collectors.toList());
    }

    private static Map<String, String> toToolSummary(ToolCallback callback) {
        ToolDefinition definition = callback.getToolDefinition();
        Map<String, String> row = new LinkedHashMap<>();
        row.put("name", definition.name());
        row.put("description", definition.description() != null ? definition.description() : "");
        row.put("source", "mcp");
        return row;
    }
}