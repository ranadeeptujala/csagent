package com.csagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rag.pgvector")
public record RagPgVectorProperties(String url, String username, String password) {
}