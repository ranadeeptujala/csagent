package com.csagent.balance;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP balance/withdrawal for payments MCP (same Postgres store as {@code spring_get_player_balance}).
 */
@RestController
@RequestMapping("/api/player")
public class PlayerBalanceApiController {

    private final PlayerBalanceService balanceService;

    public PlayerBalanceApiController(PlayerBalanceService balanceService) {
        this.balanceService = balanceService;
    }

    @GetMapping("/balance")
    public ResponseEntity<Map<String, Object>> balance(
            @RequestParam(value = "playerId", defaultValue = "default") String playerId) {
        return balanceService
                .find(playerId)
                .map(b -> ResponseEntity.ok(body(b.playerId(), b.balance(), b.currency(), b.source())))
                .orElse(ResponseEntity.ok(Map.of(
                        "playerId", playerId.strip(),
                        "found", false,
                        "message", "player not found")));
    }

    @GetMapping("/withdrawal")
    public Map<String, Object> withdrawal(@RequestParam(value = "playerId", defaultValue = "default") String playerId) {
        boolean found = balanceService.find(playerId).isPresent();
        return Map.of(
                "playerId",
                playerId.strip(),
                "eligible",
                found,
                "reason",
                found ? "account active" : "unknown player",
                "source",
                "csagent-player-api");
    }

    private static Map<String, Object> body(
            String playerId, java.math.BigDecimal balance, String currency, String source) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("playerId", playerId);
        map.put("balance", balance);
        map.put("currency", currency);
        map.put("source", source);
        map.put("found", true);
        return map;
    }
}