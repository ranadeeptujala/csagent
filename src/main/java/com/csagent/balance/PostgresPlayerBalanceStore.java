package com.csagent.balance;

import java.math.BigDecimal;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.balance.store", havingValue = "postgres")
public class PostgresPlayerBalanceStore implements PlayerBalanceStore {

    private static final Logger log = LoggerFactory.getLogger(PostgresPlayerBalanceStore.class);

    private final JdbcTemplate jdbc;

    public PostgresPlayerBalanceStore(@Qualifier("playerBalanceJdbc") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<PlayerBalance> findByPlayerId(String playerId) {
        try {
            var rows = jdbc.query(
                    """
                    SELECT player_id, balance
                    FROM players
                    WHERE player_id = ?
                    """,
                    (rs, rowNum) -> new PlayerBalance(
                            rs.getString("player_id"),
                            rs.getBigDecimal("balance"),
                            "USD",
                            sourceName()),
                    playerId);
            if (rows.isEmpty()) {
                log.info("Postgres balance: no row for playerId={}", playerId);
                return Optional.empty();
            }
            return Optional.of(rows.getFirst());
        }
        catch (Exception ex) {
            log.warn("Postgres player balance lookup failed playerId={}: {}", playerId, ex.toString());
            return Optional.empty();
        }
    }

    @Override
    public String sourceName() {
        return "postgres-player-balance";
    }

    /** Called from schema initializer; also usable for admin seeding. */
    public void upsert(String playerId, BigDecimal balance) {
        jdbc.update(
                """
                INSERT INTO players (player_id, balance)
                VALUES (?, ?)
                ON CONFLICT (player_id) DO UPDATE
                SET balance = EXCLUDED.balance
                """,
                playerId,
                balance);
    }
}