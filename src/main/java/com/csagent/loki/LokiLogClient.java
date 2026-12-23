package com.csagent.loki;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class LokiLogClient {

    private static final Logger log = LoggerFactory.getLogger(LokiLogClient.class);

    private static final Pattern LOGQL_START = Pattern.compile("^\\s*\\{");

    private final RestClient lokiClient;
    private final ObjectMapper objectMapper;
    private final boolean lokiConfigured;
    private final boolean sampleOnEmpty;
    private final String jobLabel;

    public LokiLogClient(
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            @Value("${app.loki.base-url:}") String lokiBaseUrl,
            @Value("${app.loki.job-label:csagent-demo}") String jobLabel,
            @Value("${app.loki.sample-on-empty:true}") boolean sampleOnEmpty) {
        this.objectMapper = objectMapper;
        this.jobLabel = StringUtils.hasText(jobLabel) ? jobLabel.strip() : "csagent-demo";
        this.lokiConfigured = StringUtils.hasText(lokiBaseUrl);
        this.sampleOnEmpty = sampleOnEmpty;
        this.lokiClient = lokiConfigured
                ? restClientBuilder.clone().baseUrl(lokiBaseUrl.strip().replaceAll("/$", "")).build()
                : null;
        if (lokiConfigured) {
            log.info("Loki log client: baseUrl={}, jobLabel={}, sampleOnEmpty={}", lokiBaseUrl.strip(), this.jobLabel, sampleOnEmpty);
        }
        else {
            log.warn("Loki log client: app.loki.base-url unset — set LOKI_BASE_URL");
        }
    }

    public String fetchLogs(String logqlOrKeywords, int minutesBack, int maxLines, LogQueryContext context) {
        LogQueryContext ctx = context != null ? context : new LogQueryContext(null, null);
        if (!lokiConfigured) {
            return "Loki not configured. Set LOKI_BASE_URL (app.loki.base-url).";
        }
        String logql = toLogql(logqlOrKeywords, ctx.playerId(), ctx.gameId(), jobLabel);
        long endNs = Instant.now().toEpochMilli() * 1_000_000L;
        long startNs = Instant.now().minus(minutesBack, ChronoUnit.MINUTES).toEpochMilli() * 1_000_000L;

        log.info(
                "Loki fetch: logql='{}' gameId={} playerId={} windowMin={} maxLines={}",
                logql,
                ctx.displayGameId(),
                ctx.displayPlayerId(),
                minutesBack,
                maxLines);

        String raw = queryViaLokiDirect(logql, startNs, endNs, maxLines);
        log.info("Loki raw result chars={} empty={}", raw != null ? raw.length() : 0, raw == null || raw.isBlank());
        return finalizeResult(raw, ctx);
    }

    private String queryViaLokiDirect(String logql, long startNs, long endNs, int maxLines) {
        try {
            String queryString =
                    "query="
                            + URLEncoder.encode(logql, StandardCharsets.UTF_8)
                            + "&limit="
                            + maxLines
                            + "&start="
                            + startNs
                            + "&end="
                            + endNs;
            URI uri = URI.create("/loki/api/v1/query_range?" + queryString);
            String response = lokiClient.get().uri(uri).retrieve().body(String.class);
            return formatLokiQueryRange(response, maxLines);
        }
        catch (RestClientResponseException ex) {
            return "Loki query failed: " + ex.getStatusCode() + " " + truncate(ex.getResponseBodyAsString(), 400);
        }
        catch (Exception ex) {
            return "Loki query failed: " + ex.getMessage();
        }
    }

    private String formatLokiQueryRange(String json, int maxLines) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        JsonNode results = root.path("data").path("result");
        List<String> lines = new ArrayList<>();
        if (results.isArray()) {
            for (JsonNode stream : results) {
                JsonNode values = stream.path("values");
                if (!values.isArray()) {
                    continue;
                }
                for (JsonNode pair : values) {
                    if (pair.isArray() && pair.size() >= 2) {
                        lines.add(pair.get(1).asText(""));
                    }
                    if (lines.size() >= maxLines) {
                        break;
                    }
                }
            }
        }
        if (lines.isEmpty()) {
            return "";
        }
        return String.join("\n", lines);
    }

    static String toLogql(String logqlOrKeywords, String playerId, String gameId, String jobLabel) {
        if (StringUtils.hasText(logqlOrKeywords)) {
            String trimmed = logqlOrKeywords.strip();
            if (LOGQL_START.matcher(trimmed).find()) {
                return trimmed;
            }
        }
        String keywords = StringUtils.hasText(logqlOrKeywords) ? logqlOrKeywords.strip() : "disconnect";
        String pattern = keywordRegex(keywords);
        String job = StringUtils.hasText(jobLabel) ? jobLabel.strip() : "csagent-demo";
        StringBuilder expr = new StringBuilder("{job=\"").append(escapeLogqlString(job)).append("\"} |~ \"(?i)(")
                .append(pattern)
                .append(")\"");
        if (StringUtils.hasText(gameId)) {
            expr.append(" |~ \"").append(escapeLogqlRegex(gameId.strip())).append("\"");
        }
        if (StringUtils.hasText(playerId)) {
            expr.append(" |~ \"").append(escapeLogqlRegex(playerId.strip())).append("\"");
        }
        return expr.toString();
    }

    private static String keywordRegex(String keywords) {
        String[] tokens = keywords.split("\\s+");
        StringBuilder pattern = new StringBuilder();
        for (String token : tokens) {
            if (token.isBlank()) {
                continue;
            }
            if (!pattern.isEmpty()) {
                pattern.append('|');
            }
            pattern.append(escapeLogqlRegex(token));
        }
        return pattern.isEmpty() ? escapeLogqlRegex("disconnect") : pattern.toString();
    }

    private String finalizeResult(String raw, LogQueryContext ctx) {
        if (raw == null || raw.isBlank()) {
            if (sampleOnEmpty) {
                String sample = sampleDisconnectLogs(ctx);
                log.info("Loki: no lines — returning sample demo logs ({} chars)", sample.length());
                return sample;
            }
            if (ctx.hasPlayerOrGame()) {
                return ctx.notFoundMessage();
            }
            return "No log lines matched.";
        }
        return raw;
    }

    private static String sampleDisconnectLogs(LogQueryContext ctx) {
        String player = ctx.displayPlayerId();
        String game = ctx.displayGameId();
        return """
                [sample-local] source=dummy-loki-preview playerId=%s gameId=%s event=NETWORK_TIMEOUT reason=disconnect mid-match
                [sample-local] source=dummy-loki-preview playerId=%s session=ended status=DISCONNECTED (not real Loki — set LOKI_BASE_URL or APP_LOKI_SAMPLE_ON_EMPTY=false)
                """
                .formatted(player, game, player)
                .strip();
    }

    private static String escapeLogqlRegex(String value) {
        StringBuilder regexEscaped = new StringBuilder(value.length() * 2);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (isRegexMeta(c)) {
                regexEscaped.append('\\');
            }
            regexEscaped.append(c);
        }
        return escapeLogqlString(regexEscaped.toString());
    }

    private static boolean isRegexMeta(char c) {
        return switch (c) {
            case '\\', '.', '^', '$', '*', '+', '?', '(', ')', '[', ']', '{', '}', '|' -> true;
            default -> false;
        };
    }

    private static String escapeLogqlString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}