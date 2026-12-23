package com.csagent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

@Component
public class RunbookCacheStartupLogger implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RunbookCacheStartupLogger.class);

    private final Environment environment;
    private final ObjectProvider<RedisConnectionFactory> redisConnectionFactory;

    public RunbookCacheStartupLogger(
            Environment environment, ObjectProvider<RedisConnectionFactory> redisConnectionFactory) {
        this.environment = environment;
        this.redisConnectionFactory = redisConnectionFactory;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean runbooks = environment.getProperty("app.cache.runbooks.enabled", Boolean.class, false);
        String host = environment.getProperty("spring.data.redis.host", "");
        if (runbooks) {
            log.info("Redis runbook cache ON host={} port={} ttlSeconds={} (balance NOT cached)",
                    host,
                    environment.getProperty("spring.data.redis.port", "6379"),
                    environment.getProperty("app.cache.runbooks.ttl-seconds", "600"));
            RedisConnectionFactory factory = redisConnectionFactory.getIfAvailable();
            if (factory != null) {
                try {
                    String pong = factory.getConnection().ping();
                    log.info("Redis runbook cache PING ok response={} host={}", pong, host);
                } catch (Exception e) {
                    log.error("Redis runbook cache PING failed host={} error={}", host, e.toString());
                }
            }
        } else {
            log.info("Redis runbook cache OFF — set APP_CACHE_RUNBOOKS=true and REDIS_HOST for Redis caching");
        }
    }
}