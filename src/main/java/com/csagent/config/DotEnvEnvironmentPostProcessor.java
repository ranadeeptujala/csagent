package com.csagent.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Loads {@code .env} from the project working directory (IntelliJ / {@code mvn spring-boot:run}).
 */
public class DotEnvEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String PROPERTY_SOURCE = "dotenv";

    private static final Set<String> ALWAYS_LOAD_FROM_DOTENV = Set.of(
            "AWS_BEARER_TOKEN_BEDROCK",
            "BEDROCK_PREFER_IAM",
            "AWS_DEFAULT_REGION",
            "APP_BALANCE_STORE",
            "app.balance.store",
            "APP_CHAT_PROVIDER",
            "app.chat.provider");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Path envFile = DotEnvBootstrap.resolveEnvFile();
        if (envFile == null) {
            DotEnvLoadReport.recordNotFound("user.dir=" + System.getProperty("user.dir"));
            return;
        }
        Map<String, Object> props = new HashMap<>();
        try {
            for (String line : Files.readAllLines(envFile)) {
                line = line.strip();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = line.substring(0, eq).strip();
                String value = line.substring(eq + 1).strip();
                if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
                    value = value.substring(1, value.length() - 1);
                }
                if ("AWS_DEFAULT_REGION".equals(key) && "us-east-11".equals(value)) {
                    value = "us-east-1";
                }
                boolean force = ALWAYS_LOAD_FROM_DOTENV.contains(key);
                String existing = environment.getProperty(key);
                if (force || existing == null || existing.isBlank()) {
                    props.put(key, value);
                }
            }
        }
        catch (IOException ignored) {
            return;
        }
        applyBedrockAuthToProcessEnvironment(props);
        applyChatProviderToProcessEnvironment(props);
        if (!props.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE, props));
            String chatProvider = props.getOrDefault("APP_CHAT_PROVIDER", "").toString();
            DotEnvLoadReport.record(envFile.toAbsolutePath().toString(), props.size(), chatProvider);
            System.err.println("[csagent] Loaded .env from " + envFile.toAbsolutePath() + " (" + props.size() + " keys)"
                    + (chatProvider.isBlank() ? "" : ", APP_CHAT_PROVIDER=" + chatProvider));
        }
    }

    @Override
    public int getOrder() {
        // Before ConfigDataEnvironmentPostProcessor (HIGHEST_PRECEDENCE + 10) so spring.config.import sees .env
        return Ordered.HIGHEST_PRECEDENCE + 5;
    }

    private static void applyBedrockAuthToProcessEnvironment(Map<String, Object> props) {
        String preferIam = String.valueOf(props.getOrDefault("BEDROCK_PREFER_IAM", "1")).strip();
        boolean preferBearer = "0".equals(preferIam) || "false".equalsIgnoreCase(preferIam);
        Object bearer = props.get("AWS_BEARER_TOKEN_BEDROCK");
        if (bearer != null && !bearer.toString().isBlank()) {
            ProcessEnvironmentSupport.putOrRemove("AWS_BEARER_TOKEN_BEDROCK", bearer.toString(), false);
        }
        Object region = props.get("AWS_DEFAULT_REGION");
        if (region != null && !region.toString().isBlank()) {
            ProcessEnvironmentSupport.putOrRemove("AWS_DEFAULT_REGION", region.toString(), false);
        }
        if (preferBearer) {
            props.put("app.bedrock.prefer-api-key", "true");
            ProcessEnvironmentSupport.unset("AWS_ACCESS_KEY_ID");
            ProcessEnvironmentSupport.unset("AWS_SECRET_ACCESS_KEY");
            ProcessEnvironmentSupport.unset("AWS_SESSION_TOKEN");
        }
    }

    private static void applyChatProviderToProcessEnvironment(Map<String, Object> props) {
        Object provider = props.get("APP_CHAT_PROVIDER");
        if (provider == null || provider.toString().isBlank()) {
            provider = props.get("app.chat.provider");
        }
        if (provider != null && !provider.toString().isBlank()) {
            String value = provider.toString().strip();
            ProcessEnvironmentSupport.putOrRemove("APP_CHAT_PROVIDER", value, false);
            System.setProperty("APP_CHAT_PROVIDER", value);
            props.putIfAbsent("app.chat.provider", value);
            props.putIfAbsent("spring.profiles.active", value);
        }
    }
}