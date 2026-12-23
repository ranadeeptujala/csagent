package com.csagent.agent;

import java.util.Optional;

public interface AgentHitlReplyStore {

    record PendingReply(String userMessage, String draftReply) {
    }

    void put(String threadId, String userMessage, String draftReply);

    Optional<PendingReply> get(String threadId);

    Optional<PendingReply> remove(String threadId);

    boolean has(String threadId);
}