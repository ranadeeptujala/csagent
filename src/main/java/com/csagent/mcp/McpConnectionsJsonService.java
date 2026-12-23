package com.csagent.mcp;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.ResolvableType;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class McpConnectionsJsonService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final Environment environment;

    private final ResourceLoader resourceLoader;

    private final ObjectMapper objectMapper;

    public McpConnectionsJsonService(Environment environment, ResourceLoader resourceLoader, ObjectMapper objectMapper) {
        this.environment = environment;
        this.resourceLoader = resourceLoader;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> toJsonMap() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("configFormat", "spring-ai-mcp-client");
        body.put("clientEnabled", environment.getProperty("spring.ai.mcp.client.enabled", Boolean.class, false));
        body.put("maintainVia", List.of("application-mcp.yml", "mcp-servers.json"));
        body.put("stdio", bindConnections("spring.ai.mcp.client.stdio.connections"));
        body.put("sse", bindConnections("spring.ai.mcp.client.sse.connections"));
        body.put("streamableHttp", bindConnections("spring.ai.mcp.client.streamable-http.connections"));
        body.put("mcpServersJson", loadMcpServersJsonFile());
        return body;
    }

    private Map<String, Object> bindConnections(String prefix) {
        ResolvableType nested = ResolvableType.forClassWithGenerics(
                Map.class, ResolvableType.forClass(String.class), ResolvableType.forClass(String.class));
        ResolvableType type = ResolvableType.forClassWithGenerics(
                Map.class, ResolvableType.forClass(String.class), nested);
        try {
            Map<String, Map<String, String>> bound = Binder.get(environment)
                    .bind(prefix, Bindable.of(type))
                    .map(bind -> castConnectionMap(bind))
                    .orElse(Map.of());
            return new LinkedHashMap<>(bound);
        }
        catch (BindException ex) {
            // stdio configs may include list args — fall back to flattened keys we care about
            return bindConnectionsFallback(prefix, ex.getMessage());
        }
    }

    private Map<String, Object> bindConnectionsFallback(String prefix, String bindError) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (prefix.contains("streamable-http")) {
            Map<String, String> payments = new LinkedHashMap<>();
            putEnv(payments, prefix + ".payments.url");
            putEnv(payments, prefix + ".payments.endpoint");
            if (!payments.isEmpty()) {
                out.put("payments", payments);
            }
        }
        if (prefix.contains("stdio")) {
            Map<String, String> filesystem = new LinkedHashMap<>();
            putEnv(filesystem, prefix + ".filesystem.transport");
            putEnv(filesystem, prefix + ".filesystem.command");
            putEnv(filesystem, prefix + ".filesystem.args[0]");
            putEnv(filesystem, prefix + ".filesystem.args[1]");
            putEnv(filesystem, prefix + ".filesystem.args[2]");
            if (!filesystem.isEmpty()) {
                out.put("filesystem", filesystem);
            }
        }
        if (out.isEmpty()) {
            out.put("_note", "Could not bind " + prefix + ": " + bindError);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, String>> castConnectionMap(Object bind) {
        return (Map<String, Map<String, String>>) bind;
    }

    private void putEnv(Map<String, String> target, String key) {
        String value = environment.getProperty(key);
        if (!StringUtils.hasText(value)) {
            return;
        }
        String shortKey = key.substring(key.lastIndexOf('.') + 1);
        target.put(shortKey, value);
    }

    private Map<String, Object> loadMcpServersJsonFile() {
        String location = environment.getProperty("spring.ai.mcp.client.stdio.servers-configuration", "");
        if (!StringUtils.hasText(location)) {
            return Map.of("configured", false, "hint", "Set spring.ai.mcp.client.stdio.servers-configuration to use JSON");
        }

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("configured", true);
        envelope.put("location", location);

        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            envelope.put("error", "Resource not found: " + location);
            return envelope;
        }

        try (InputStream in = resource.getInputStream()) {
            Map<String, Object> parsed = objectMapper.readValue(in, MAP_TYPE);
            envelope.put("document", parsed);
            Object servers = parsed.get("mcpServers");
            if (servers instanceof Map<?, ?> map) {
                envelope.put("serverNames", map.keySet());
            }
        }
        catch (IOException ex) {
            envelope.put("error", ex.getMessage());
        }
        return envelope;
    }
}