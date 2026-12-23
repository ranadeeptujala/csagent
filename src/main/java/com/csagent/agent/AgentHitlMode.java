package com.csagent.agent;

import org.springframework.util.StringUtils;

public enum AgentHitlMode {
    OFF,
    TOOLS,
    REPLY,
    FULL;

    public static AgentHitlMode parse(String raw) {
        if (!StringUtils.hasText(raw)) {
            return OFF;
        }
        return switch (raw.trim().toLowerCase()) {
            case "true", "tools", "tool" -> TOOLS;
            case "reply", "response" -> REPLY;
            case "full", "all" -> FULL;
            case "false", "off", "none" -> OFF;
            default -> OFF;
        };
    }

    boolean toolApproval() {
        return this == TOOLS || this == FULL;
    }

    boolean replyReview() {
        return this == REPLY || this == FULL;
    }
}