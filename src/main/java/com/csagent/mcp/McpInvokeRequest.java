package com.csagent.mcp;

import java.util.Map;

public record McpInvokeRequest(String toolName, Map<String, Object> arguments) {}