package com.csagent.config;

import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;

@Configuration
@EnableCaching
public class RunbookRedisCacheConfig {

    @Bean
    @Primary
    @ConditionalOnProperty(name = "app.cache.runbooks.enabled", havingValue = "true")
    CacheManager runbookRedisCacheManager(RedisConnectionFactory connectionFactory,
            org.springframework.core.env.Environment env) {
        long seconds = env.getProperty("app.cache.runbooks.ttl-seconds", Long.class, 600L);
        RedisCacheConfiguration config = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofSeconds(seconds))
                .disableCachingNullValues();
        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(config)
                .build();
    }

    @Bean
    @Primary
    @ConditionalOnProperty(name = "app.cache.runbooks.enabled", havingValue = "false", matchIfMissing = true)
    CacheManager runbookNoOpCacheManager() {
        return new NoOpCacheManager();
    }
}