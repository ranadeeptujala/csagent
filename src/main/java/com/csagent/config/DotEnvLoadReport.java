package com.csagent.config;

/**
 * Set during {@link DotEnvEnvironmentPostProcessor} for diagnostics (e.g. /api/models/active).
 */
public final class DotEnvLoadReport {

    private static volatile String loadedFrom;
    private static volatile String chatProviderFromFile;
    private static volatile int keyCount;

    private DotEnvLoadReport() {}

    static void record(String path, int keys, String chatProvider) {
        loadedFrom = path;
        keyCount = keys;
        chatProviderFromFile = chatProvider;
    }

    static void recordNotFound(String hint) {
        loadedFrom = "";
        keyCount = 0;
        chatProviderFromFile = "";
        lastHint = hint;
    }

    private static volatile String lastHint = "";

    public static String lastHint() {
        return lastHint != null ? lastHint : "";
    }

    public static String loadedFrom() {
        return loadedFrom != null ? loadedFrom : "";
    }

    public static int keyCount() {
        return keyCount;
    }

    public static String chatProviderFromFile() {
        return chatProviderFromFile != null ? chatProviderFromFile : "";
    }
}