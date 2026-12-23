CREATE TABLE IF NOT EXISTS agent_thread_checkpoints (
    thread_id        VARCHAR(128) PRIMARY KEY,
  checkpoint_bytes BYTEA        NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_thread_hitl_pending (
    thread_id    VARCHAR(128) PRIMARY KEY,
    user_message TEXT         NOT NULL,
    draft_reply  TEXT         NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);