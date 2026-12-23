package com.csagent.agent;

import java.util.regex.Pattern;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Lightweight post-check: block obvious general-knowledge answers when no runbook/tool evidence appears.
 */
@Component
public class AgentGroundingEnforcer {

    private static final Pattern OFF_TOPIC_USER = Pattern.compile(
            "(?i)\\b(cricket|world\\s*cup|icc\\b|football|soccer|nba\\b|nfl\\b|election|president\\s+of|"
                    + "who\\s+won\\s+the|celebrity|movie\\s+about|taylor\\s+swift)\\b");

    private static final Pattern GROUNDING_EVIDENCE = Pattern.compile(
            "(?i)\\b(\\[source=|spring_get_player_balance|mcp_get_player_balance|mcp_check_player_withdrawal|"
                    + "spring_query_grafana_logs|runbook|loki|grafana|"
                    + "postgres-player-balance|no indexed context|no runbook)\\b");

    public String enforce(String userMessage, String reply) {
        if (!StringUtils.hasText(reply)) {
            return reply;
        }
        if (userMessage != null && OFF_TOPIC_USER.matcher(userMessage).find()) {
            if (!GROUNDING_EVIDENCE.matcher(reply).find()
                    && !reply.strip().toLowerCase().startsWith("i only answer")) {
                return AgentGuardrails.OUT_OF_SCOPE_REFUSAL;
            }
        }
        return reply;
    }
}