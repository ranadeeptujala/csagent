package com.csagent.loki;

public record LogQueryContext(String gameId, String playerId) {

    public String displayGameId() {
        return blank(gameId) ? "n/a" : gameId.strip();
    }

    public String displayPlayerId() {
        return blank(playerId) ? "n/a" : playerId.strip();
    }

    public boolean hasPlayerOrGame() {
        return !blank(gameId) || !blank(playerId);
    }

    public String notFoundMessage() {
        return "Logs not found for gameId="
                + displayGameId()
                + ", playerId="
                + displayPlayerId()
                + ". Loki may still be ingesting—wait briefly and retry the query with a wider time window.";
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}