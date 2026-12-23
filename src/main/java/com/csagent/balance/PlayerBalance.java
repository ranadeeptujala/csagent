package com.csagent.balance;

import java.math.BigDecimal;

public record PlayerBalance(String playerId, BigDecimal balance, String currency, String source) {

    /** Plain one-liner for agent + UI (no markdown). */
    public String toAgentLine() {
        return "Player %s balance: %s %s (from %s via spring_get_player_balance)."
                .formatted(
                        playerId,
                        balance.stripTrailingZeros().toPlainString(),
                        currency != null && !currency.isBlank() ? currency : "USD",
                        source != null && !source.isBlank() ? source : "player-balance");
    }

    public String toJson() {
        return "{\"playerId\":\""
                + escapeJson(playerId)
                + "\",\"balance\":"
                + balance.stripTrailingZeros().toPlainString()
                + ",\"currency\":\""
                + escapeJson(currency)
                + "\",\"source\":\""
                + escapeJson(source)
                + "\"}";
    }

    private static String escapeJson(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}