package com.csagent.agent;

import java.util.regex.Pattern;

/**
 * Nova / some models may emit {@code <thinking>} blocks; keep user-facing replies clean.
 */
final class AgentReplySanitizer {

    static final String THINKING_ONLY_FAILURE = "Agent stopped after internal reasoning without calling tools or answering. "
            + "Retry the request; ensure Bedrock model access and check logs for tool errors.";

    private static final Pattern THINKING_BLOCK = Pattern.compile("(?is)<thinking>.*?</thinking>");

    private AgentReplySanitizer() {
    }

    static String forUser(String raw) {
        if (raw == null || raw.isBlank()) {
            return "No response from agent.";
        }
        String stripped = THINKING_BLOCK.matcher(raw).replaceAll("").strip();
        if (!stripped.isBlank()) {
            return stripped;
        }
        if (THINKING_BLOCK.matcher(raw).find()) {
            return THINKING_ONLY_FAILURE;
        }
        return raw.strip();
    }

    static boolean isThinkingOnlyFailure(String reply) {
        return THINKING_ONLY_FAILURE.equals(reply);
    }
}