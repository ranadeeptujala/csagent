package com.csagent.agent;

import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.action.InterruptionMetadata;
import org.bsc.langgraph4j.checkpoint.BaseCheckpointSaver;
import org.bsc.langgraph4j.spring.ai.agentexecutor.AgentExecutorEx;
import java.util.Arrays;
import java.util.Set;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.csagent.tools.GrafanaLogsTool;
import com.csagent.tools.LoggingToolCallbacks;
import com.csagent.tools.PaymentsMcpCompatibleTool;
import com.csagent.tools.PlayerBalanceTool;
import com.csagent.tools.RunbookSearchTool;

@Configuration
public class LangGraphAgentConfig {

    private static final Set<String> PAYMENTS_MCP_TOOL_NAMES =
            Set.of("mcp_get_player_balance", "mcp_check_player_withdrawal");

    @Bean
    CompiledGraph<AgentExecutorEx.State> agentGraph(
            ChatModel chatModel,
            ObjectProvider<RunbookSearchTool> runbookSearchTool,
            ObjectProvider<PlayerBalanceTool> playerBalanceTool,
            ObjectProvider<PaymentsMcpCompatibleTool> paymentsMcpTools,
            GrafanaLogsTool grafanaLogsTool,
            ObjectProvider<SyncMcpToolCallbackProvider> mcpTools,
            BaseCheckpointSaver agentCheckpointSaver,
            @Value("${app.agent.hitl.enabled:true}") boolean hitlEnabled,
            @Value("${app.balance.tool:spring}") String balanceTool,
            @Value("${app.balance.mcp.remote:false}") boolean balanceMcpRemote) {
        boolean balanceViaMcp = "mcp".equalsIgnoreCase(balanceTool.strip());
        String balanceToolName = balanceViaMcp ? "mcp_get_player_balance" : "spring_get_player_balance";
        String withdrawalToolName = "mcp_check_player_withdrawal";
        Object runbookTool = runbookSearchTool.getIfAvailable();
        if (runbookTool == null) {
            throw new IllegalStateException(
                    "No runbook search tool — enable app.rag.enabled=true (google/aws profile)");
        }
        try {
            var builder = AgentExecutorEx.builder()
                    .chatModel(chatModel)
                    .toolsFromObject(runbookTool)
                    .toolsFromObject(grafanaLogsTool);
            playerBalanceTool.ifAvailable(builder::toolsFromObject);
            paymentsMcpTools.ifAvailable(builder::toolsFromObject);
            if (hitlEnabled) {
                builder.approvalOn(balanceToolName, (nodeId, state) -> balanceApprovalMetadata(nodeId, state, balanceToolName));
                if (balanceViaMcp) {
                    builder.approvalOn(withdrawalToolName, LangGraphAgentConfig::withdrawalApprovalMetadata);
                }
                builder.approvalOn("spring_query_grafana_logs", LangGraphAgentConfig::grafanaApprovalMetadata);
            }
            String balanceLine = balanceViaMcp
                    ? """
                            - Wallet/balance/funds/purchase credit/billing amount: %s when funds are in scope.
                              Withdrawal limits: %s when the user asks about cash-out or withdrawal eligibility.
                            """
                            .formatted(balanceToolName, withdrawalToolName)
                    : """
                            - Wallet/balance/funds/purchase credit/billing amount: %s only when funds are clearly in scope.
                            """
                            .formatted(balanceToolName);
            String balanceDisconnect = "Do NOT call %s for disconnect-only tickets.".formatted(balanceToolName);
            builder.defaultSystem(
                    """
                            You are a CS/IT assistant for game disconnections and payment support.
                            Infer what the user needs from their full natural-language message — not from single keywords.
                            Do not treat bare words like "disconnect" or "balance" as commands; understand the question, then choose tools.
                            Tool choice (one topic per tool — do not mix by keyword alone):
                            - Session/match/network/disconnect/timeout/reconnect: spring_query_grafana_logs + spring_search_runbooks (domain game).
                              %s
                            %s
                              Repeat the tool's one-line result verbatim (plain text, no ### headers or bullet lists).
                              If the tool says the player was not found, do not state balance 0 — say the account does not exist.
                              Do NOT call spring_query_grafana_logs for balance-only questions.
                            - If the user asks BOTH (e.g. disconnected AND missing purchase credit), call the relevant tools for each part and answer in two clear sections.
                            Tool naming: spring_* are Spring AI @Tool beans. mcp_* payment tools use the player store; other mcp_* may come from the MCP client (e.g. local filesystem).
                            Never output <thinking> tags or internal monologue to the user.
                            Call tools when needed; human approval for balance/logs may happen in the HITL UI after you request a tool.
                            Use the tool-calling API for tools; do not only plan tools inside <thinking>.
                            For connectivity/session issues, pass gameId and playerId to spring_query_grafana_logs when known.
                            If the tool reports no logs or "Logs not found" for those ids, do not conclude the disconnect did not happen:
                            logs may still be ingesting into Loki/Grafana (typical delay seconds to a few minutes).
                            Tell the user to wait for ingestion, then retry with a wider minutesBack window or ask again shortly;
                            you may call spring_query_grafana_logs again in the same thread if appropriate.
                            Still use spring_search_runbooks (domain game) for procedural steps while waiting.
                            For procedural answers, use spring_search_runbooks.
                            Use domain 'game' for disconnect issues and 'payments' for billing/fraud runbooks.
                            Use other mcp_* only when the user needs local files outside the vector index.
                            Be concise and cite runbook or tool sources. Escalate when runbooks do not cover the case.
                            """
                            .formatted(balanceDisconnect, balanceLine.strip())
                    + AgentGuardrails.AGENT_SYSTEM_APPEND);

            mcpTools.ifAvailable(provider -> {
                var stream = Arrays.stream(provider.getToolCallbacks());
                if (balanceViaMcp && !balanceMcpRemote) {
                    stream = stream.filter(cb -> !PAYMENTS_MCP_TOOL_NAMES.contains(cb.getToolDefinition().name()));
                }
                ToolCallback[] callbacks = stream.toArray(ToolCallback[]::new);
                if (callbacks.length > 0) {
                    builder.tools(LoggingToolCallbacks.wrapAll(callbacks, "mcp"));
                }
            });

            StateGraph<AgentExecutorEx.State> graph = builder.build();
            var compileConfig =
                    CompileConfig.builder().checkpointSaver(agentCheckpointSaver).build();
            return graph.compile(compileConfig);
        }
        catch (GraphStateException ex) {
            throw new IllegalStateException("Failed to compile agent graph", ex);
        }
    }

    private static InterruptionMetadata<AgentExecutorEx.State> balanceApprovalMetadata(
            String nodeId, AgentExecutorEx.State state, String toolName) {
        return InterruptionMetadata.builder(nodeId, state)
                .addMetadata("label", "Approve balance lookup (" + toolName + ")?")
                .addMetadata("toolName", toolName)
                .build();
    }

    private static InterruptionMetadata<AgentExecutorEx.State> withdrawalApprovalMetadata(
            String nodeId, AgentExecutorEx.State state) {
        return InterruptionMetadata.builder(nodeId, state)
                .addMetadata("label", "Approve withdrawal check (mcp_check_player_withdrawal)?")
                .addMetadata("toolName", "mcp_check_player_withdrawal")
                .build();
    }

    private static InterruptionMetadata<AgentExecutorEx.State> grafanaApprovalMetadata(
            String nodeId, AgentExecutorEx.State state) {
        return InterruptionMetadata.builder(nodeId, state)
                .addMetadata("label", "Approve Grafana / Loki log query (spring_query_grafana_logs)?")
                .addMetadata("toolName", "spring_query_grafana_logs")
                .build();
    }
}