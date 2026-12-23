package com.csagent.config;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class ActiveChatBackendStartupLogger implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ActiveChatBackendStartupLogger.class);

    private final Environment environment;

    public ActiveChatBackendStartupLogger(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        Map<String, Object> snapshot = activeModelsSnapshot();
        String profiles = environment.getActiveProfiles().length == 0
                ? "default"
                : String.join(",", environment.getActiveProfiles());
        String provider = String.valueOf(snapshot.get("chatProvider"));
        ChatBackendResolver.ChatBackend chat = ChatBackendResolver.resolveChat(environment);
        ChatBackendResolver.EmbeddingBackend embed = ChatBackendResolver.resolveEmbedding(environment);

        log.info("========== ACTIVE MODELS (profiles={}) ==========", profiles);
        log.info("  chatProvider={}  APP_CHAT_PROVIDER={}",
                provider,
                environment.getProperty("APP_CHAT_PROVIDER", "(unset)"));
        log.info("  spring.ai.model.chat={}", environment.getProperty("spring.ai.model.chat", "(unset)"));
        log.info("  chat.route={}  chat.modelId={}  chat.litellmAlias={}",
                chat.route(),
                chat.modelId(),
                chat.litellmAlias() != null ? chat.litellmAlias() : "-");
        if (chat.litellmBaseUrl() != null) {
            log.info("  litellm.baseUrl={}", chat.litellmBaseUrl());
        }
        if (chat.regionOrLocation() != null) {
            log.info("  chat.regionOrLocation={}", chat.regionOrLocation());
        }
        if (snapshot.containsKey("google")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> g = (Map<String, Object>) snapshot.get("google");
            log.info("  google.projectId={}  google.location={}  google.vertexModel={}",
                    g.get("projectId"),
                    g.get("location"),
                    g.get("vertexModel"));
        }
        if (snapshot.containsKey("aws")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> a = (Map<String, Object>) snapshot.get("aws");
            log.info("  aws.region={}  aws.bedrockChatModel={}  aws.bedrockEmbedModel={}",
                    a.get("region"),
                    a.get("bedrockChatModel"),
                    a.get("bedrockEmbedModel"));
        }
        log.info("  CHAT (summary): {}", chat.humanSummary());
        log.info("  EMBED: {}", embed.humanSummary());
        log.info("  HTTP snapshot: GET /api/models/active");
        log.info("  Per request: grep 'Chat model call:' ({})", LoggingChatModel.class.getSimpleName());
        log.info("=================================================");
        warnIfProviderMismatch(provider, chat);
    }

    private void warnIfProviderMismatch(String provider, ChatBackendResolver.ChatBackend chat) {
        if ("google".equals(provider) && "BEDROCK_DIRECT".equals(chat.route())) {
            log.error(
                    "MISMATCH: APP_CHAT_PROVIDER=google but chat.route=BEDROCK_DIRECT — "
                            + "restart app after .env change; use mvn spring-boot:run; "
                            + "check IDE env does not override APP_CHAT_PROVIDER=aws");
        }
    }

    public Map<String, Object> activeModelsSnapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("profiles", environment.getActiveProfiles());
        out.put("springProfilesActive", environment.getProperty("spring.profiles.active", ""));
        out.put(
                "appChatProviderEnv",
                firstNonBlank(
                        environment.getProperty("APP_CHAT_PROVIDER"),
                        System.getenv("APP_CHAT_PROVIDER"),
                        System.getProperty("APP_CHAT_PROVIDER"),
                        DotEnvLoadReport.chatProviderFromFile(),
                        "(unset)"));
        Map<String, Object> dotenv = new LinkedHashMap<>();
        dotenv.put("loadedFrom", DotEnvLoadReport.loadedFrom());
        dotenv.put("keyCount", DotEnvLoadReport.keyCount());
        dotenv.put("chatProviderInFile", DotEnvLoadReport.chatProviderFromFile());
        dotenv.put("hint", DotEnvLoadReport.lastHint());
        out.put("dotenv", dotenv);
        out.put(
                "chatProvider",
                firstNonBlank(
                        environment.getProperty("app.chat.provider"),
                        environment.getProperty("APP_CHAT_PROVIDER"),
                        "aws"));
        out.put("chat", ChatBackendResolver.resolveChat(environment).toMap());
        String provider = firstNonBlank(
                environment.getProperty("app.chat.provider"), environment.getProperty("APP_CHAT_PROVIDER"), "aws");
        if ("google".equals(provider)) {
            out.put(
                    "google",
                    Map.of(
                            "projectId",
                            nullToEmpty(environment.getProperty("app.google.project-id")),
                            "location",
                            environment.getProperty("app.google.location", "global"),
                            "vertexModel",
                            nullToEmpty(environment.getProperty("app.google.vertex.model"))));
        }
        if ("aws".equals(provider) || "aws-litellm".equals(provider)) {
            out.put(
                    "aws",
                    Map.of(
                            "region",
                            environment.getProperty("spring.ai.bedrock.aws.region", "us-east-1"),
                            "bedrockChatModel",
                            nullToEmpty(environment.getProperty("spring.ai.bedrock.converse.chat.options.model")),
                            "bedrockEmbedModel",
                            nullToEmpty(environment.getProperty("spring.ai.bedrock.titan.embedding.model"))));
        }
        out.put("embedding", Map.of(
                "route",
                ChatBackendResolver.resolveEmbedding(environment).route(),
                "modelId",
                ChatBackendResolver.resolveEmbedding(environment).modelId()));
        return out;
    }

    private static String nullToEmpty(String value) {
        return value != null ? value : "";
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return "aws";
    }
}