package com.csagent.dummy;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stand-in player service for local agent demos (always returns balance 0).
 */
@RestController
@RequestMapping("/api/dummy/player")
public class DummyPlayerServiceController {

    private static final Logger log = LoggerFactory.getLogger(DummyPlayerServiceController.class);

    @GetMapping("/balance")
    public Map<String, Object> balance(
            @RequestParam(value = "playerId", defaultValue = "default") String playerId) {
        log.info("Dummy player service: balance lookup playerId={}", playerId);
        return Map.of(
                "playerId", playerId,
                "balance", 99,
                "currency", "USD",
                "source", "dummy-player-service");
    }

    @GetMapping("/withdrawal")
    public Map<String, Object> withdrawal(
            @RequestParam(value = "playerId", defaultValue = "default") String playerId) {
        log.info("Dummy player service: withdrawal check playerId={}", playerId);
        return Map.of(
                "playerId", playerId,
                "eligible", true,
                "reason", "within daily limit",
                "source", "dummy-withdrawal-service");
    }
}