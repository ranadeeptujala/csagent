package com.csagent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

@Component
public class ChatProviderStartupValidator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ChatProviderStartupValidator.class);

    private final Environment environment;

    public ChatProviderStartupValidator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String provider = environment.getProperty("app.chat.provider", "aws");
        if ("google".equals(provider) || "aws-litellm".equals(provider)) {
            if (!ClassUtils.isPresent(
                    "org.springframework.ai.openai.OpenAiChatModel", getClass().getClassLoader())) {
                log.error(
                        "app.chat.provider={} needs spring-ai-starter-model-openai — run: mvn clean compile spring-boot:run",
                        provider);
            }
        }
        if ("google".equals(provider)) {
            String project = environment.getProperty("app.google.project-id", "");
            if (project.isBlank()) {
                log.warn("app.chat.provider=google but GCP_PROJECT_ID (app.google.project-id) is empty");
            }
        }
    }
}