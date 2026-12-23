package com.csagent.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.csagent.balance.PlayerBalanceService;

/** In-JVM {@code mcp_*} balance/withdrawal tools ({@code app.balance.tool=mcp}). */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(
        "'${app.balance.tool:}'.equalsIgnoreCase('mcp') && !'${app.balance.mcp.remote:false}'.equalsIgnoreCase('true')")
public class PaymentsMcpCompatibleTool {

    private static final Logger log = LoggerFactory.getLogger(PaymentsMcpCompatibleTool.class);

    private final PlayerBalanceService balanceService;

    public PaymentsMcpCompatibleTool(PlayerBalanceService balanceService) {
        this.balanceService = balanceService;
    }

    @Tool(
            name = "mcp_get_player_balance",
            description = "MCP-shaped tool (in-JVM, same data as payments MCP → balance HTTP API). "
                    + "Returns one plain line for the agent to relay verbatim.")
    public String getPlayerBalance(
            @ToolParam(description = "Player id; default if omitted", required = false) String playerId) {
        String id = playerId == null || playerId.isBlank() ? "default" : playerId.strip();
        log.info("Payments MCP-compatible tool: mcp_get_player_balance playerId={}", id);
        String line = balanceService.lookupMcpBalanceLine(id);
        log.info("Payments MCP-compatible tool: balance line={}", line);
        return line;
    }

    @Tool(
            name = "mcp_check_player_withdrawal",
            description = "MCP-shaped tool (in-JVM, same data as payments MCP → withdrawal HTTP API). "
                    + "Returns one plain line for withdrawal eligibility.")
    public String checkPlayerWithdrawal(
            @ToolParam(description = "Player id; default if omitted", required = false) String playerId) {
        String id = playerId == null || playerId.isBlank() ? "default" : playerId.strip();
        log.info("Payments MCP-compatible tool: mcp_check_player_withdrawal playerId={}", id);
        String line = balanceService.lookupMcpWithdrawalLine(id);
        log.info("Payments MCP-compatible tool: withdrawal line={}", line);
        return line;
    }
}