package com.csagent.config;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

@RestController
@RequestMapping("/api")
@ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "openai")
public class LiteLlmHealthController {

    private final String litellmBaseUrl;
    private final String litellmChatAlias;

    public LiteLlmHealthController(
            @Value("${spring.ai.openai.base-url}") String litellmBaseUrl,
            @Value("${spring.ai.openai.chat.options.model:cs-claude}") String litellmChatAlias) {
        this.litellmBaseUrl = litellmBaseUrl;
        this.litellmChatAlias = litellmChatAlias;
    }

    @GetMapping("/litellm-health")
    public Map<String, Object> litellmHealth() {
        try {
            RestClient.create(litellmBaseUrl).get().uri("/health/liveliness").retrieve().toBodilessEntity();
            return Map.of(
                    "litellmBaseUrl",
                    litellmBaseUrl,
                    "litellmChatAlias",
                    litellmChatAlias,
                    "status",
                    "reachable");
        }
        catch (Exception ex) {
            return Map.of(
                    "litellmBaseUrl",
                    litellmBaseUrl,
                    "litellmChatAlias",
                    litellmChatAlias,
                    "status",
                    "unreachable",
                    "hint",
                    "docker compose -f docker-compose.litellm.yml up -d");
        }
    }
}