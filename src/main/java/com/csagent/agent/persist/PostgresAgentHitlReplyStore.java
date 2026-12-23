package com.csagent.agent.persist;

import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.csagent.agent.AgentHitlReplyStore;

@Component
@ConditionalOnProperty(name = "app.agent.checkpoint.store", havingValue = "postgres")
public class PostgresAgentHitlReplyStore implements AgentHitlReplyStore {

    private final JdbcTemplate jdbc;

    public PostgresAgentHitlReplyStore(@Qualifier("playerBalanceJdbc") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void put(String threadId, String userMessage, String draftReply) {
        jdbc.update(
                """
                INSERT INTO agent_thread_hitl_pending (thread_id, user_message, draft_reply, updated_at)
                VALUES (?, ?, ?, NOW())
                ON CONFLICT (thread_id) DO UPDATE
                SET user_message = EXCLUDED.user_message,
                    draft_reply = EXCLUDED.draft_reply,
                    updated_at = EXCLUDED.updated_at
                """,
                threadId,
                userMessage,
                draftReply);
    }

    @Override
    public Optional<PendingReply> get(String threadId) {
        var rows = jdbc.query(
                """
                SELECT user_message, draft_reply FROM agent_thread_hitl_pending WHERE thread_id = ?
                """,
                (rs, rowNum) -> new PendingReply(rs.getString(1), rs.getString(2)),
                threadId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    @Override
    public Optional<PendingReply> remove(String threadId) {
        var rows = jdbc.query(
                """
                DELETE FROM agent_thread_hitl_pending
                WHERE thread_id = ?
                RETURNING user_message, draft_reply
                """,
                (rs, rowNum) -> new PendingReply(rs.getString(1), rs.getString(2)),
                threadId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    @Override
    public boolean has(String threadId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM agent_thread_hitl_pending WHERE thread_id = ?", Integer.class, threadId);
        return count != null && count > 0;
    }
}