package com.csagent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.balance.store", havingValue = "postgres")
public class PlayerBalanceStartupLogger implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PlayerBalanceStartupLogger.class);

    private final Environment environment;

    public PlayerBalanceStartupLogger(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String url = environment.getProperty("app.balance.postgres.url", "");
        String user = environment.getProperty("app.balance.postgres.username", "");
        log.info("Player balance Postgres: url={}, user={}", url, user);
        if (url.contains(":5432/") && !url.contains("@")) {
            log.warn(
                    "PLAYER_DB_URL uses port 5432 — on macOS that is often local Postgres "
                            + "(no role 'postgres'). Use Docker on port 5433: "
                            + "jdbc:postgresql://127.0.0.1:5433/test");
        }
    }
}