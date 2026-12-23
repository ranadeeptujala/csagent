package com.csagent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.model.bedrock.autoconfigure.BedrockAwsConnectionProperties;
import org.springframework.ai.model.bedrock.converse.autoconfigure.BedrockConverseProxyChatAutoConfiguration;
import org.springframework.ai.model.bedrock.titan.autoconfigure.BedrockTitanEmbeddingAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;

import com.csagent.config.ChatProviderConditions.OnAwsChatProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.token.credentials.SdkToken;
import software.amazon.awssdk.auth.token.credentials.SdkTokenProvider;
import software.amazon.awssdk.auth.token.credentials.StaticTokenProvider;
import software.amazon.awssdk.identity.spi.TokenIdentity;
import software.amazon.awssdk.regions.providers.AwsRegionProvider;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;

/**
 * Runs before Spring AI Bedrock auto-config so chat/embed clients do not use {@code ~/.aws/credentials}.
 */
@AutoConfiguration(before = {
        org.springframework.ai.model.bedrock.autoconfigure.BedrockAwsConnectionConfiguration.class,
        BedrockConverseProxyChatAutoConfiguration.class,
        BedrockTitanEmbeddingAutoConfiguration.class
})
@OnAwsChatProvider
@ConditionalOnExpression("""
        T(org.springframework.util.StringUtils).hasText('${AWS_BEARER_TOKEN_BEDROCK:}')
        && (!'${BEDROCK_PREFER_IAM:0}'.equals('1') && !'${BEDROCK_PREFER_IAM:0}'.equalsIgnoreCase('true'))
        """)
public class BedrockApiKeyClientConfiguration {

    private static final Logger log = LoggerFactory.getLogger(BedrockApiKeyClientConfiguration.class);

    @Bean(name = "credentialsProvider")
    @Primary
    AwsCredentialsProvider bedrockApiKeyCredentialsProvider(Environment env) {
        log.info("Bedrock auth: API key mode (BEDROCK_PREFER_IAM={}, token present)",
                env.getProperty("BEDROCK_PREFER_IAM", "0"));
        return AnonymousCredentialsProvider.create();
    }

    @Bean
    @Primary
    BedrockRuntimeClient bedrockRuntimeClient(
            Environment env,
            AwsRegionProvider regionProvider,
            BedrockAwsConnectionProperties connectionProperties) {
        return syncClient(env, regionProvider, connectionProperties);
    }

    @Bean
    @Primary
    BedrockRuntimeAsyncClient bedrockRuntimeAsyncClient(
            Environment env,
            AwsRegionProvider regionProvider,
            BedrockAwsConnectionProperties connectionProperties) {
        var builder = BedrockRuntimeAsyncClient.builder()
            .region(regionProvider.getRegion())
            .credentialsProvider(AnonymousCredentialsProvider.create())
            .tokenProvider(bearerTokenProvider(env));
        if (connectionProperties.getTimeout() != null) {
            builder.overrideConfiguration(
                cfg -> cfg.apiCallTimeout(connectionProperties.getTimeout()));
        }
        return builder.build();
    }

    private static BedrockRuntimeClient syncClient(
            Environment env,
            AwsRegionProvider regionProvider,
            BedrockAwsConnectionProperties connectionProperties) {
        var builder = BedrockRuntimeClient.builder()
            .region(regionProvider.getRegion())
            .credentialsProvider(AnonymousCredentialsProvider.create())
            .tokenProvider(bearerTokenProvider(env));
        if (connectionProperties.getTimeout() != null) {
            builder.overrideConfiguration(
                cfg -> cfg.apiCallTimeout(connectionProperties.getTimeout()));
        }
        return builder.build();
    }

    private static SdkTokenProvider bearerTokenProvider(Environment env) {
        String bearer = resolveBearerToken(env);
        if (!StringUtils.hasText(bearer)) {
            throw new IllegalStateException("AWS_BEARER_TOKEN_BEDROCK is required in API-key mode "
                    + "(set in csagent/.env or export before start)");
        }
        SdkToken token = (SdkToken) TokenIdentity.create(bearer.strip());
        return StaticTokenProvider.create(token);
    }

    static String resolveBearerToken(Environment env) {
        String bearer = env.getProperty("AWS_BEARER_TOKEN_BEDROCK");
        if (!StringUtils.hasText(bearer)) {
            bearer = System.getProperty("AWS_BEARER_TOKEN_BEDROCK");
        }
        if (!StringUtils.hasText(bearer)) {
            bearer = System.getenv("AWS_BEARER_TOKEN_BEDROCK");
        }
        return bearer != null ? bearer.strip() : "";
    }
}