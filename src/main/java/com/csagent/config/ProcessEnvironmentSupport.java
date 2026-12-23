package com.csagent.config;

import java.util.Map;

/**
 * Exposes .env values to the AWS SDK, which reads {@code AWS_BEARER_TOKEN_BEDROCK} from the process environment.
 */
final class ProcessEnvironmentSupport {

    private ProcessEnvironmentSupport() {
    }

    static void putOrRemove(String key, String value, boolean removeWhenBlank) {
        try {
            Class<?> processEnvironment = Class.forName("java.lang.ProcessEnvironment");
            @SuppressWarnings("unchecked")
            Map<String, String> writable = (Map<String, String>) processEnvironment
                .getDeclaredMethod("getenv")
                .invoke(null);
            if (removeWhenBlank && (value == null || value.isBlank())) {
                writable.remove(key);
                return;
            }
            if (value != null && !value.isBlank()) {
                writable.put(key, value);
            }
        }
        catch (ReflectiveOperationException | ClassCastException ignored) {
            System.err.println("[csagent] Could not set process env " + key
                    + "; export it before start: set -a && source .env && set +a");
        }
    }

    static void unset(String key) {
        putOrRemove(key, null, true);
    }
}