package com.csagent.springai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SpringAiStackCatalog {

    private static final List<Map<String, String>> SPRING_AI_TOOLS = List.of(
            Map.of(
                    "name",
                    "spring_search_runbooks",
                    "description",
                    "Spring AI @Tool (not MCP): pgvector search over CS runbooks.",
                    "source",
                    "spring-ai-tool"),
            Map.of(
                    "name",
                    "spring_get_player_balance",
                    "description",
                    "Spring AI @Tool: dummy player service wallet balance (GET /api/dummy/player/balance).",
                    "source",
                    "spring-ai-tool"),
            Map.of(
                    "name",
                    "spring_query_grafana_logs",
                    "description",
                    "Spring AI @Tool: Loki log query for disconnects and errors.",
                    "source",
                    "spring-ai-tool"));

    private static final List<String> DEPENDENCIES = List.of(
            "spring-boot-starter-web",
            "spring-ai-starter-model-bedrock-converse",
            "spring-ai-starter-model-openai",
            "spring-ai-starter-model-bedrock",
            "spring-ai-starter-vector-store-pgvector",
            "spring-ai-advisors-vector-store",
            "spring-ai-pdf-document-reader",
            "langgraph4j-springai-agentexecutor",
            "spring-ai-starter-mcp-client");

    private SpringAiStackCatalog() {
    }

    public static Map<String, Object> section() {
        return section(null);
    }

    public static Map<String, Object> section(org.springframework.core.env.Environment env) {
        Map<String, Object> springAi = new LinkedHashMap<>();
        springAi.put("stack", "spring-ai");
        springAi.put("tools", SPRING_AI_TOOLS);
        springAi.put("dependencies", DEPENDENCIES);
        springAi.put("rag", ragSection());
        if (env != null) {
            Map<String, String> bedrock = new LinkedHashMap<>();
            bedrock.put("chatModel", env.getProperty("spring.ai.bedrock.converse.chat.options.model", ""));
            bedrock.put("embedding", env.getProperty("spring.ai.model.embedding", ""));
            bedrock.put("titanModel", env.getProperty("spring.ai.bedrock.titan.embedding.model", ""));
            bedrock.put("cohereModel", env.getProperty("spring.ai.bedrock.cohere.embedding.model", ""));
            bedrock.put("activeProfiles", String.join(",", env.getActiveProfiles()));
            springAi.put("bedrock", bedrock);
        }
        return springAi;
    }

    private static Map<String, Object> ragSection() {
        Map<String, Object> rag = new LinkedHashMap<>();
        rag.put("id", "spring-ai-rag");
        rag.put("active", true);
        rag.put("profile", "default");
        rag.put("chatPath", "/api/rag/chat");
        rag.put("vectorStore", "pgvector");
        rag.put("embedModel", "amazon.titan-embed-text-v2:0 (profile cohere-embed → cohere.embed-english-v3)");
        rag.put("advisor", "QuestionAnswerAdvisor");
        return rag;
    }
}