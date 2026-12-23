package com.csagent.balance;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.balance.postgres")
public record PlayerBalancePostgresProperties(String url, String username, String password) {
}