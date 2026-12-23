package com.csagent.agent.persist;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.csagent.agent.AgentHitlReplyStore;

@Component
@ConditionalOnProperty(name = "app.agent.checkpoint.store", havingValue = "memory", matchIfMissing = false)
public class InMemoryAgentHitlReplyStore implements AgentHitlReplyStore {

    private final Map<String, PendingReply> pending = new ConcurrentHashMap<>();

    @Override
    public void put(String threadId, String userMessage, String draftReply) {
        pending.put(threadId, new PendingReply(userMessage, draftReply));
    }

    @Override
    public Optional<PendingReply> get(String threadId) {
        return Optional.ofNullable(pending.get(threadId));
    }

    @Override
    public Optional<PendingReply> remove(String threadId) {
        return Optional.ofNullable(pending.remove(threadId));
    }

    @Override
    public boolean has(String threadId) {
        return pending.containsKey(threadId);
    }
}