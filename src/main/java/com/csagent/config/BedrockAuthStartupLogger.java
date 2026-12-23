package com.csagent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.csagent.config.ChatProviderConditions.OnAwsChatProvider;

@Component
@OnAwsChatProvider
public class BedrockAuthStartupLogger implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BedrockAuthStartupLogger.class);

    private final Environment environment;

    public BedrockAuthStartupLogger(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean bearer = StringUtils.hasText(BedrockApiKeyClientConfiguration.resolveBearerToken(environment));
        String preferIam = environment.getProperty("BEDROCK_PREFER_IAM", "(unset)");
        boolean iamEnv = StringUtils.hasText(System.getenv("AWS_ACCESS_KEY_ID"));
        log.info("Bedrock startup: AWS_BEARER_TOKEN_BEDROCK loaded={}, BEDROCK_PREFER_IAM={}, "
                + "process AWS_ACCESS_KEY_ID set={}", bearer, preferIam, iamEnv);
        if (bearer && !"1".equals(preferIam) && !"true".equalsIgnoreCase(preferIam)) {
            log.info("Expected Bedrock calls via API key — if 403 mentions IAM user ranadeepdev, "
                    + "remove AWS keys from the IDE run configuration and restart.");
        }

        String[] profiles = environment.getActiveProfiles();
        String chatProvider = environment.getProperty("app.chat.provider", environment.getProperty("APP_CHAT_PROVIDER", "aws"));
        log.info("Chat provider: APP_CHAT_PROVIDER={}", chatProvider);
        String chatModel = environment.getProperty("spring.ai.bedrock.converse.chat.options.model", "(default)");
        String embedKind = environment.getProperty("spring.ai.model.embedding", "(default)");
        String titan = environment.getProperty("spring.ai.bedrock.titan.embedding.model", "");
        String cohere = environment.getProperty("spring.ai.bedrock.cohere.embedding.model", "");
        log.info("Bedrock models: activeProfiles={}, chat={}, embedding={}, titan={}, cohere={}",
                profiles.length == 0 ? "default" : String.join(",", profiles),
                chatModel,
                embedKind,
                titan,
                cohere.isBlank() ? "off" : cohere);
        if ("bedrock-cohere".equals(embedKind) || java.util.Arrays.asList(profiles).contains("cohere-embed")) {
            log.warn("Cohere embeddings need AWS Marketplace + valid payment card. "
                    + "For local dev use Titan only: do not activate profile cohere-embed.");
        }
        if (embedKind.contains("bedrock") && !bearer && !"1".equals(preferIam)) {
            log.error(
                    "Bedrock embeddings need AWS_BEARER_TOKEN_BEDROCK in .env (Authorization header missing). "
                            + "Restart from csagent dir or set CSAGENT_DOTENV_PATH to .env");
        }
    }
}