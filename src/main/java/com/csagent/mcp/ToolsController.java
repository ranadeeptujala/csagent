package com.csagent.mcp;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;

import com.csagent.springai.SpringAiStackCatalog;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tools")
public class ToolsController {

    private final ObjectProvider<SyncMcpToolCallbackProvider> mcpTools;
    private final Environment environment;

    public ToolsController(ObjectProvider<SyncMcpToolCallbackProvider> mcpTools, Environment environment) {
        this.mcpTools = mcpTools;
        this.environment = environment;
    }

    @GetMapping
    public Map<String, Object> catalog() {
        var provider = mcpTools.getIfAvailable();
        List<Map<String, String>> mcp = provider == null
                ? List.of()
                : Arrays.stream(provider.getToolCallbacks())
                        .map(ToolsController::mcpRow)
                        .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("springAi", SpringAiStackCatalog.section(environment));
        body.put("mcp", mcp);
        return body;
    }

    private static Map<String, String> mcpRow(ToolCallback callback) {
        ToolDefinition definition = callback.getToolDefinition();
        Map<String, String> row = new LinkedHashMap<>();
        row.put("name", definition.name());
        row.put("description", definition.description() != null ? definition.description() : "");
        row.put("source", "mcp");
        return row;
    }
}