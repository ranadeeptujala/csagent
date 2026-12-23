package com.csagent.agent;

import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Per-thread reject counts for HITL tool / reply review (capped re-search loops).
 */
@Component
public class AgentHitlRejectCounter {

    public record Snapshot(int attempt, int max) {
    }

    private final int maxRetries;
    private final ConcurrentHashMap<String, Integer> toolRejects = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> replyRejects = new ConcurrentHashMap<>();

    public AgentHitlRejectCounter(@Value("${app.agent.hitl.max-reject-retries:4}") int maxRetries) {
        this.maxRetries = Math.max(1, maxRetries);
    }

    int maxRetries() {
        return maxRetries;
    }

    int incrementToolReject(String threadId) {
        return toolRejects.merge(threadId, 1, Integer::sum);
    }

    int incrementReplyReject(String threadId) {
        return replyRejects.merge(threadId, 1, Integer::sum);
    }

    void reset(String threadId) {
        toolRejects.remove(threadId);
        replyRejects.remove(threadId);
    }

    Snapshot snapshotTool(String threadId) {
        return new Snapshot(toolRejects.getOrDefault(threadId, 0), maxRetries);
    }

    Snapshot snapshotReply(String threadId) {
        return new Snapshot(replyRejects.getOrDefault(threadId, 0), maxRetries);
    }
}