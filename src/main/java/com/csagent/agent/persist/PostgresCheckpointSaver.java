package com.csagent.agent.persist;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedList;

import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.checkpoint.BaseCheckpointSaver;
import org.bsc.langgraph4j.checkpoint.Checkpoint;
import org.bsc.langgraph4j.checkpoint.FileSystemSaver;
import org.bsc.langgraph4j.serializer.StateSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import com.csagent.agent.AgentThreadIds;

/**
 * LangGraph4j checkpoints in Postgres (survives JVM restart). Uses {@link FileSystemSaver} binary format.
 */
public class PostgresCheckpointSaver extends FileSystemSaver {

    private static final Logger log = LoggerFactory.getLogger(PostgresCheckpointSaver.class);

    private static final Path CHECKPOINT_WORK_DIR =
            Path.of(System.getProperty("java.io.tmpdir"), "csagent-langgraph-checkpoints");

    private final JdbcTemplate jdbc;

    public PostgresCheckpointSaver(JdbcTemplate jdbc, StateSerializer<? extends org.bsc.langgraph4j.state.AgentState> stateSerializer) {
        super(CHECKPOINT_WORK_DIR, stateSerializer);
        this.jdbc = jdbc;
    }

    @Override
    protected LinkedList<Checkpoint> loadedCheckpoints(RunnableConfig config, LinkedList<Checkpoint> checkpoints)
            throws Exception {
        hydrateLocalFileFromPostgres(config);
        return super.loadedCheckpoints(config, checkpoints);
    }

    @Override
    protected void insertedCheckpoint(RunnableConfig config, LinkedList<Checkpoint> checkpoints, Checkpoint checkpoint)
            throws Exception {
        super.insertedCheckpoint(config, checkpoints, checkpoint);
        syncLocalFileToPostgres(config);
    }

    @Override
    protected void releasedCheckpoints(
            RunnableConfig config, LinkedList<Checkpoint> checkpoints, BaseCheckpointSaver.Tag tag) throws Exception {
        super.releasedCheckpoints(config, checkpoints, tag);
        String threadId = effectiveThreadId(config);
        jdbc.update("DELETE FROM agent_thread_checkpoints WHERE thread_id = ?", threadId);
        log.debug("Released Postgres checkpoints for threadId={}", threadId);
    }

    private void hydrateLocalFileFromPostgres(RunnableConfig config) throws IOException {
        Path localFile = checkpointFile(config);
        if (Files.exists(localFile)) {
            return;
        }
        String threadId = effectiveThreadId(config);
        byte[] bytes = jdbc.query(
                "SELECT checkpoint_bytes FROM agent_thread_checkpoints WHERE thread_id = ?",
                rs -> rs.next() ? rs.getBytes(1) : null,
                threadId);
        if (bytes == null || bytes.length == 0) {
            return;
        }
        Files.createDirectories(CHECKPOINT_WORK_DIR);
        Files.write(localFile, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        log.debug("Hydrated {} checkpoint bytes from Postgres for threadId={}", bytes.length, threadId);
    }

    private void syncLocalFileToPostgres(RunnableConfig config) throws IOException {
        Path localFile = checkpointFile(config);
        if (!Files.exists(localFile)) {
            return;
        }
        byte[] bytes = Files.readAllBytes(localFile);
        String threadId = effectiveThreadId(config);
        jdbc.update(
                """
                INSERT INTO agent_thread_checkpoints (thread_id, checkpoint_bytes, updated_at)
                VALUES (?, ?, NOW())
                ON CONFLICT (thread_id) DO UPDATE
                SET checkpoint_bytes = EXCLUDED.checkpoint_bytes,
                    updated_at = EXCLUDED.updated_at
                """,
                threadId,
                bytes);
        log.debug("Persisted {} checkpoint bytes to Postgres for threadId={}", bytes.length, threadId);
    }

    /** Same path layout as {@link FileSystemSaver} (thread-&lt;id&gt;.saver). */
    private static Path checkpointFile(RunnableConfig config) {
        String threadId = effectiveThreadId(config);
        Path workDir = CHECKPOINT_WORK_DIR.toAbsolutePath().normalize();
        Path localFile = workDir.resolve("thread-" + threadId + EXTENSION).normalize();
        if (!localFile.startsWith(workDir)) {
            throw new IllegalArgumentException("threadId resolves outside the checkpoint directory");
        }
        return localFile;
    }

    private static String effectiveThreadId(RunnableConfig config) {
        return AgentThreadIds.requireValid(config.threadId().orElse(BaseCheckpointSaver.THREAD_ID_DEFAULT));
    }
}