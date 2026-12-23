package com.csagent.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Set;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Bedrock chat beans when {@code app.chat.provider} is {@code aws} or {@code aws-litellm}.
 * RAG (pgvector + ingest) loads when {@code app.rag.enabled=true} on any provider (e.g. google + Vertex embed).
 */
public final class ChatProviderConditions {

    private static final Set<String> BEDROCK_CHAT_PROVIDERS = Set.of("aws", "aws-litellm");

    private ChatProviderConditions() {}

    static boolean isAwsChatProvider(ConditionContext context) {
        String provider = firstNonBlank(
                context.getEnvironment().getProperty("app.chat.provider"),
                context.getEnvironment().getProperty("APP_CHAT_PROVIDER"),
                "aws");
        return BEDROCK_CHAT_PROVIDERS.contains(provider);
    }

    static boolean isGoogleChatProvider(ConditionContext context) {
        return "google".equals(firstNonBlank(
                context.getEnvironment().getProperty("app.chat.provider"),
                context.getEnvironment().getProperty("APP_CHAT_PROVIDER"),
                ""));
    }

    static boolean isRagEnabled(ConditionContext context) {
        String flag = context.getEnvironment().getProperty("app.rag.enabled");
        if (flag != null && !flag.isBlank()) {
            return "true".equalsIgnoreCase(flag.strip());
        }
        return isAwsChatProvider(context);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.strip();
            }
        }
        return "";
    }

    @Target({ElementType.TYPE, ElementType.METHOD})
    @Retention(RetentionPolicy.RUNTIME)
    @Documented
    @Conditional(AwsChatProviderCondition.class)
    public @interface OnAwsChatProvider {}

    @Target({ElementType.TYPE, ElementType.METHOD})
    @Retention(RetentionPolicy.RUNTIME)
    @Documented
    @Conditional(GoogleChatProviderCondition.class)
    public @interface OnGoogleChatProvider {}

    @Target({ElementType.TYPE, ElementType.METHOD})
    @Retention(RetentionPolicy.RUNTIME)
    @Documented
    @Conditional(RagEnabledCondition.class)
    public @interface OnRagEnabled {}

    static final class AwsChatProviderCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return isAwsChatProvider(context);
        }
    }

    static final class GoogleChatProviderCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return isGoogleChatProvider(context);
        }
    }

    static final class RagEnabledCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return isRagEnabled(context);
        }
    }
}