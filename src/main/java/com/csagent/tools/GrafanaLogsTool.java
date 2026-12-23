package com.csagent.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.csagent.loki.LogQueryContext;
import com.csagent.loki.LokiLogClient;

@Component
public class GrafanaLogsTool {

    private static final Logger log = LoggerFactory.getLogger(GrafanaLogsTool.class);

    private final LokiLogClient logClient;

    public GrafanaLogsTool(LokiLogClient logClient) {
        this.logClient = logClient;
    }

    @Tool(
            name = "spring_query_grafana_logs",
            description = "Spring AI @Tool. Query Grafana (Loki) for disconnects, timeouts, session drops, and network errors. "
                    + "Use for match/session/connectivity tickets — not for wallet/balance-only questions. "
                    + "Pass playerId and gameId when known. If nothing matches, ingestion may still be in progress.")
    public String queryGrafanaLogs(
            @ToolParam(description = "LogQL or keywords (e.g. disconnect). Default: disconnect", required = false)
                    String query,
            @ToolParam(description = "Player id to filter logs", required = false) String playerId,
            @ToolParam(description = "Game or match id to filter logs", required = false) String gameId,
            @ToolParam(description = "How many minutes back to search", required = false) Integer minutesBack,
            @ToolParam(description = "Max log lines to return (default 30)", required = false) Integer maxLines) {
        int window = minutesBack != null && minutesBack > 0 ? minutesBack : 60;
        int limit = maxLines != null && maxLines > 0 ? Math.min(maxLines, 200) : 30;
        String q = query == null || query.isBlank() ? "disconnect" : query;
        LogQueryContext context = new LogQueryContext(gameId, playerId);
        log.info("Grafana logs tool: query={}, gameId={}, playerId={}, minutesBack={}, maxLines={}",
                q, context.displayGameId(), context.displayPlayerId(), window, limit);
        long start = System.currentTimeMillis();
        String result = logClient.fetchLogs(q, window, limit, context);
        log.info(
                "Grafana logs tool: spring_query_grafana_logs done in {} ms — {} chars — preview: {}",
                System.currentTimeMillis() - start,
                result.length(),
                preview(result, 200));
        log.debug("Grafana logs tool full result:\n{}", result);
        return result;
    }

    private static String preview(String text, int max) {
        if (text == null) {
            return "";
        }
        String one = text.replaceAll("\\s+", " ").strip();
        return one.length() <= max ? one : one.substring(0, max) + "…";
    }
}