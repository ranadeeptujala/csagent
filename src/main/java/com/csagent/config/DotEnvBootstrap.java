package com.csagent.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import com.csagent.CsAgentApplication;

/**
 * Loads {@code .env} before Spring starts (IntelliJ often uses a cwd where {@code .env} is not visible).
 */
public final class DotEnvBootstrap {

    private static final Set<String> ALWAYS_LOAD = Set.of(
            "AWS_BEARER_TOKEN_BEDROCK",
            "BEDROCK_PREFER_IAM",
            "AWS_DEFAULT_REGION",
            "APP_BALANCE_STORE",
            "app.balance.store",
            "APP_CHAT_PROVIDER",
            "app.chat.provider");

    private static volatile boolean applied;

    private DotEnvBootstrap() {}

    /** Call from {@link CsAgentApplication#main} before {@code SpringApplication.run}. */
    public static void loadBeforeSpring() {
        if (applied) {
            return;
        }
        Path envFile = resolveEnvFile();
        if (envFile == null) {
            DotEnvLoadReport.recordNotFound(System.getProperty("user.dir", "."));
            System.err.println("[csagent] No .env found (user.dir=" + System.getProperty("user.dir")
                    + "). Set CSAGENT_DOTENV_PATH or EnvFile in the IDE.");
            applied = true;
            return;
        }
        try {
            Map<String, Object> props = parseEnvFile(envFile);
            applyToSystem(props);
            DotEnvLoadReport.record(envFile.toAbsolutePath().toString(), props.size(),
                    String.valueOf(props.getOrDefault("APP_CHAT_PROVIDER", "")));
            System.err.println("[csagent] Loaded .env from " + envFile.toAbsolutePath() + " (" + props.size() + " keys)"
                    + (props.containsKey("APP_CHAT_PROVIDER")
                            ? ", APP_CHAT_PROVIDER=" + props.get("APP_CHAT_PROVIDER")
                            : ""));
            applied = true;
        }
        catch (IOException ex) {
            DotEnvLoadReport.recordNotFound(envFile + " (read failed: " + ex.getMessage() + ")");
            System.err.println("[csagent] Failed to read .env: " + ex.getMessage());
            applied = true;
        }
    }

    static Map<String, Object> parseEnvFile(Path envFile) throws IOException {
        Map<String, Object> props = new HashMap<>();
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
            if (key.endsWith("_FILE") && value.contains(".json")) {
                int end = value.indexOf(".json");
                value = value.substring(0, end + 5).strip();
            }
            props.put(key, value);
        }
        return props;
    }

    static void applyToSystem(Map<String, Object> props) {
        for (Map.Entry<String, Object> e : props.entrySet()) {
            String key = e.getKey();
            String value = e.getValue().toString();
            // .env is source of truth for local runs (IDE + mvn)
            System.setProperty(key, value);
        }
        Object provider = props.get("APP_CHAT_PROVIDER");
        if (provider == null || provider.toString().isBlank()) {
            provider = props.get("app.chat.provider");
        }
        if (provider != null && !provider.toString().isBlank()) {
            String value = provider.toString().strip();
            ProcessEnvironmentSupport.putOrRemove("APP_CHAT_PROVIDER", value, false);
            System.setProperty("APP_CHAT_PROVIDER", value);
            System.setProperty("spring.profiles.active", value);
        }
        Object bearer = props.get("AWS_BEARER_TOKEN_BEDROCK");
        if (bearer != null && !bearer.toString().isBlank()) {
            ProcessEnvironmentSupport.putOrRemove("AWS_BEARER_TOKEN_BEDROCK", bearer.toString(), false);
        }
        Object region = props.get("AWS_DEFAULT_REGION");
        if (region != null && !region.toString().isBlank()) {
            ProcessEnvironmentSupport.putOrRemove("AWS_DEFAULT_REGION", region.toString(), false);
        }
    }

    static Path resolveEnvFile() {
        String explicit = System.getProperty("CSAGENT_DOTENV_PATH");
        if (explicit == null || explicit.isBlank()) {
            explicit = System.getenv("CSAGENT_DOTENV_PATH");
        }
        if (explicit != null && !explicit.isBlank()) {
            Path path = Path.of(explicit);
            if (Files.isRegularFile(path)) {
                return path;
            }
        }

        String cwd = System.getProperty("user.dir", ".");
        Path[] candidates = {
            Path.of(cwd, ".env"),
            Path.of(cwd, "csagent", ".env"),
        };
        for (Path path : candidates) {
            if (Files.isRegularFile(path)) {
                return path;
            }
        }

        Path fromClasspath = resolveBesideCompiledClasses();
        if (fromClasspath != null) {
            return fromClasspath;
        }

        Path walk = Path.of(cwd).toAbsolutePath().normalize();
        for (int depth = 0; depth < 8 && walk != null; depth++) {
            Path env = walk.resolve(".env");
            if (Files.isRegularFile(env)) {
                return env;
            }
            walk = walk.getParent();
        }
        return null;
    }

  /** {@code target/classes} or {@code out/production/classes} → project root {@code .env}. */
    private static Path resolveBesideCompiledClasses() {
        try {
            var url = CsAgentApplication.class.getProtectionDomain().getCodeSource().getLocation();
            if (url == null) {
                return null;
            }
            Path classes = Path.of(url.toURI()).toAbsolutePath().normalize();
            // .../csagent/target/classes → .../csagent/.env
            Path dir = classes;
            for (int i = 0; i < 4 && dir != null; i++) {
                Path env = dir.resolve(".env");
                if (Files.isRegularFile(env)) {
                    return env;
                }
                dir = dir.getParent();
            }
        }
        catch (Exception ignored) {
            return null;
        }
        return null;
    }
}