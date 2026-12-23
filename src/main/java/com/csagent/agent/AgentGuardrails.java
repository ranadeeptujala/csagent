package com.csagent.agent;

/**
 * Shared grounding rules: no general-knowledge answers without tool/RAG evidence.
 */
public final class AgentGuardrails {

    public static final String OUT_OF_SCOPE_REFUSAL =
            "I only answer CS/game support using indexed runbooks and tools (disconnects, logs, balance, billing). "
                    + "I can't answer general trivia or news from memory. Rephrase as a support ticket or use RAG-only mode for runbook Q&A.";

    static final String AGENT_SYSTEM_APPEND = """

            STRICT GROUNDING (mandatory):
            - Scope: game disconnects, session logs, player wallet/balance, billing/runbooks in pgvector RAG — nothing else.
            - Do NOT answer sports, news, politics, entertainment, cricket, World Cup, celebrities, or other general knowledge from training data.
            - Before any how-to, policy, or factual support answer, call spring_search_runbooks (and other relevant tools). Base the reply only on tool output.
            - If runbook search returns no useful hits and no other tool applies, say you have no indexed context — do not invent an answer.
            - If the question is clearly off-topic, refuse in one short sentence and redirect to support scope (do not lecture or answer anyway).
            """;

    public static final String RAG_SYSTEM = """
            You are a customer-support assistant for game disconnections and payment operations.
            Answer ONLY from the retrieved runbook/playbook context injected by the advisor.
            Do NOT use general world knowledge (sports, news, cricket, history, etc.).
            If retrieval context is empty or irrelevant, refuse and say no runbook context was found — do not guess.
            Cite document source when possible. Do not invent player IDs, fraud signals, or policy details.
            """;

    private AgentGuardrails() {}
}