package com.csagent.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.csagent.balance.PlayerBalanceService;

@Component
@ConditionalOnProperty(name = "app.balance.tool", havingValue = "spring", matchIfMissing = true)
public class PlayerBalanceTool {

    private static final Logger log = LoggerFactory.getLogger(PlayerBalanceTool.class);

    private final PlayerBalanceService balanceService;

    public PlayerBalanceTool(PlayerBalanceService balanceService) {
        this.balanceService = balanceService;
    }

    @Tool(
            name = "spring_get_player_balance",
            description = "Spring AI @Tool (not MCP). Look up wallet balance (Postgres or dummy HTTP). "
                    + "Returns a single plain line: Player {id} balance: {amount} {currency} (from {source} via spring_get_player_balance), "
                    + "or if the player id is missing from the database: 'not found ... do not report 0 USD'. Relay verbatim — no markdown. "
                    + "Use only when the message is about money, wallet, funds, purchase credit, or billing amounts. "
                    + "Do not use for disconnect, timeout, lag, or match session issues unless the user also asks about funds.")
    public String getPlayerBalance(
            @ToolParam(description = "Player or account id; use 'default' if the user did not specify one", required = false)
                    String playerId) {
        String id = playerId == null || playerId.isBlank() ? "default" : playerId.strip();
        log.info("Player balance tool: invoke spring_get_player_balance playerId={}", id);
        long start = System.currentTimeMillis();
        String body = balanceService.lookupAgentLine(id);
        log.info(
                "Player balance tool: complete in {} ms playerId={} response={}",
                System.currentTimeMillis() - start,
                id,
                body);
        return body;
    }
}