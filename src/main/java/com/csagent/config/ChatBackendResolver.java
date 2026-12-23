package com.csagent.config;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.core.env.Environment;

/**
 * Resolves which chat provider is active (Bedrock direct, Bedrock/Vertex via LiteLLM).
 */
public final class ChatBackendResolver {

    private ChatBackendResolver() {}

    public record ChatBackend(
            String route,
            String litellmAlias,
            String modelId,
            String litellmBaseUrl,
            String regionOrLocation) {

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("route", route);
            m.put("modelId", modelId);
            if (litellmAlias != null) {
                m.put("litellmAlias", litellmAlias);
            }
            if (litellmBaseUrl != null) {
                m.put("litellmBaseUrl", litellmBaseUrl);
            }
            if (regionOrLocation != null) {
                m.put("regionOrLocation", regionOrLocation);
            }
            return m;
        }

        String humanSummary() {
            return switch (route) {
                case "VERTEX_VIA_LITELLM" -> "Vertex AI via LiteLLM (alias=%s, model=%s, location=%s, proxy=%s)"
                        .formatted(litellmAlias, modelId, regionOrLocation, litellmBaseUrl);
                case "BEDROCK_VIA_LITELLM" -> "Bedrock via LiteLLM (alias=%s, proxy=%s)"
                        .formatted(litellmAlias, litellmBaseUrl);
                case "BEDROCK_DIRECT" -> "Bedrock direct (model=%s, region=%s)".formatted(modelId, regionOrLocation);
                default -> route + " model=" + modelId;
            };
        }
    }

    public record EmbeddingBackend(String route, String modelId, String region) {
        String humanSummary() {
            return "Embeddings: %s (model=%s, region=%s)".formatted(route, modelId, region);
        }
    }

    public static ChatBackend resolveChat(Environment env) {
        String provider = env.getProperty("app.chat.provider", "aws");
        String chatKind = env.getProperty("spring.ai.model.chat", "bedrock-converse");
        boolean litellmProfile = Arrays.asList(env.getActiveProfiles()).contains("litellm");
        boolean googleProvider = "google".equals(provider);
        if ("openai".equals(chatKind) || litellmProfile || googleProvider || "aws-litellm".equals(provider)) {
            String alias = env.getProperty("spring.ai.openai.chat.options.model", "cs-claude");
            String baseUrl = env.getProperty("spring.ai.openai.base-url", "http://localhost:4000");
            if (googleProvider || "cs-gemini".equals(alias)) {
                String vertexModel = firstNonBlank(
                        env.getProperty("app.google.vertex.model"),
                        env.getProperty("LITELLM_VERTEX_MODEL"),
                        "vertex_ai/gemini");
                String location = firstNonBlank(
                        env.getProperty("app.google.location"), env.getProperty("GCP_LOCATION", "global"));
                return new ChatBackend("VERTEX_VIA_LITELLM", alias, vertexModel, baseUrl, location);
            }
            String upstream = firstNonBlank(
                    env.getProperty("spring.ai.bedrock.converse.chat.options.model"),
                    "bedrock/us.anthropic.claude-sonnet-4-5-20250929-v1:0");
            return new ChatBackend("BEDROCK_VIA_LITELLM", alias, upstream, baseUrl,
                    env.getProperty("spring.ai.bedrock.aws.region", "us-east-1"));
        }
        String bedrockChat = env.getProperty("spring.ai.bedrock.converse.chat.options.model", "(default)");
        String region = env.getProperty("spring.ai.bedrock.aws.region", "us-east-1");
        return new ChatBackend("BEDROCK_DIRECT", null, bedrockChat, null, region);
    }

    public static EmbeddingBackend resolveEmbedding(Environment env) {
        String provider = env.getProperty("app.chat.provider", env.getProperty("APP_CHAT_PROVIDER", "aws"));
        boolean ragEnabled = "true".equalsIgnoreCase(env.getProperty("app.rag.enabled", ""));
        if ("google".equals(provider)) {
            if (!ragEnabled) {
                return new EmbeddingBackend("DISABLED", "(app.rag.enabled=false)", "");
            }
            String alias = env.getProperty("spring.ai.openai.embedding.options.model", "cs-vertex-embed");
            String upstream = firstNonBlank(
                    env.getProperty("LITELLM_VERTEX_EMBED_MODEL"), "vertex_ai/text-embedding-004");
            String location = firstNonBlank(
                    env.getProperty("app.google.location"), env.getProperty("GCP_LOCATION", "global"));
            return new EmbeddingBackend("VERTEX_VIA_LITELLM", alias + " → " + upstream, location);
        }
        String kind = env.getProperty("spring.ai.model.embedding", "bedrock-titan");
        String region = env.getProperty("spring.ai.bedrock.aws.region", "us-east-1");
        if (kind.contains("cohere")) {
            return new EmbeddingBackend(
                    "BEDROCK_COHERE",
                    env.getProperty("spring.ai.bedrock.cohere.embedding.model", ""),
                    region);
        }
        return new EmbeddingBackend(
                "BEDROCK_TITAN",
                env.getProperty("spring.ai.bedrock.titan.embedding.model", "amazon.titan-embed-text-v2:0"),
                region);
    }

    public static String formatChatCall(ChatBackend backend, int messageCount, String optionsModel) {
        String modelHint = optionsModel != null && !optionsModel.isBlank() ? optionsModel : backend.modelId();
        return "Chat model call: route=%s modelId=%s litellmAlias=%s messages=%s"
                .formatted(
                        backend.route(),
                        modelHint,
                        backend.litellmAlias() != null ? backend.litellmAlias() : "-",
                        messageCount);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return "";
    }
}