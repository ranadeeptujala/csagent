package com.csagent.agent;

import java.util.regex.Pattern;

/**
 * Client thread ids are stored in {@code VARCHAR(128)} columns and interpolated into checkpoint
 * file names. Keep them path-safe and within the schema limit.
 */
public final class AgentThreadIds {

    public static final int MAX_LENGTH = 128;

    private static final Pattern SAFE = Pattern.compile("^[A-Za-z0-9$][A-Za-z0-9._$-]{0,127}$");

    private AgentThreadIds() {}

    public static String requireValid(String threadId) {
        if (threadId == null || threadId.isBlank()) {
            throw new IllegalArgumentException("threadId is required");
        }
        String id = threadId.strip();
        if (id.length() > MAX_LENGTH || id.contains("..") || !SAFE.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "threadId must be 1-" + MAX_LENGTH
                            + " characters of letters, digits, '.', '_', '-', or '$'");
        }
        return id;
    }
}
