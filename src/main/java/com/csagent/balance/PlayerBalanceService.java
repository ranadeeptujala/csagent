package com.csagent.balance;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class PlayerBalanceService {

    private static final Logger log = LoggerFactory.getLogger(PlayerBalanceService.class);

    private final PlayerBalanceStore store;

    public PlayerBalanceService(PlayerBalanceStore store) {
        this.store = store;
        log.info("Player balance service using store={} (never cached — real-time)", store.sourceName());
    }

    public Optional<PlayerBalance> find(String playerId) {
        return store.findByPlayerId(normalizePlayerId(playerId));
    }

    public String lookupJson(String playerId) {
        String id = normalizePlayerId(playerId);
        return store.findByPlayerId(id)
                .map(PlayerBalance::toJson)
                .orElse(notFoundJson(id));
    }

    public String lookupAgentLine(String playerId) {
        String id = normalizePlayerId(playerId);
        return store.findByPlayerId(id).map(PlayerBalance::toAgentLine).orElse(notFoundAgentLine(id));
    }

    /** Same wording as payments MCP {@code get_player_balance}. */
    public String lookupMcpBalanceLine(String playerId) {
        String id = normalizePlayerId(playerId);
        return store.findByPlayerId(id)
                .map(b -> "Player %s balance: %s %s (from %s via mcp_get_player_balance)."
                        .formatted(b.playerId(), b.balance(), b.currency(), b.source()))
                .orElse("Player %s not found in balance service — do not report 0 USD.".formatted(id));
    }

    /** Same wording as payments MCP {@code check_player_withdrawal}. */
    public String lookupMcpWithdrawalLine(String playerId) {
        String id = normalizePlayerId(playerId);
        boolean found = store.findByPlayerId(id).isPresent();
        String reason = found ? "account active" : "unknown player";
        return "Withdrawal for player %s: %s — %s (from csagent-player-api via mcp_check_player_withdrawal)."
                .formatted(id, found ? "eligible" : "not eligible", reason);
    }

    private static String normalizePlayerId(String playerId) {
        return playerId == null || playerId.isBlank() ? "default" : playerId.strip();
    }

    private String notFoundAgentLine(String playerId) {
        return "Player %s not found in %s (no row in players table) — balance unknown; do not report 0 USD."
                .formatted(playerId, store.sourceName());
    }

    private String notFoundJson(String playerId) {
        return "{\"playerId\":\""
                + playerId.replace("\\", "\\\\").replace("\"", "\\\"")
                + "\",\"found\":false,\"source\":\""
                + store.sourceName()
                + "\",\"message\":\"no wallet record\"}";
    }
}