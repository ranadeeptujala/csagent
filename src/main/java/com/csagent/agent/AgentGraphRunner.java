package com.csagent.agent;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.GraphResult;
import org.bsc.langgraph4j.NodeOutput;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.action.InterruptionMetadata;
import org.bsc.langgraph4j.agent.AgentEx;
import org.bsc.langgraph4j.prebuilt.MessagesState;
import org.bsc.langgraph4j.spring.ai.agentexecutor.AgentExecutorEx;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

@Service
public class AgentGraphRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentGraphRunner.class);
    private static final int MAX_HITL_STEPS = 25;

    private final ThreadLocal<String> graphFailureReason = new ThreadLocal<>();

    private final CompiledGraph<AgentExecutorEx.State> agentGraph;

    public AgentGraphRunner(CompiledGraph<AgentExecutorEx.State> agentGraph) {
        this.agentGraph = agentGraph;
    }

    public record RunResult(
            String status,
            String threadId,
            String reply,
            String message,
            String approvalType,
            String label,
            String toolName) {

        static RunResult completed(String threadId, String message, String reply) {
            return new RunResult("completed", threadId, reply, message, null, null, null);
        }

        static RunResult awaitingTool(String threadId, String message, String label, String toolName) {
            return new RunResult("awaiting_approval", threadId, null, message, "tool", label, toolName);
        }

        static RunResult awaitingReply(String threadId, String message, String draftReply) {
            return new RunResult("awaiting_reply_review", threadId, draftReply, message, "reply", "Review agent reply before sending to customer", null);
        }
    }

    String ensureThreadId(String threadId) {
        if (threadId != null && !threadId.isBlank()) {
            return AgentThreadIds.requireValid(threadId);
        }
        return "thread-" + UUID.randomUUID();
    }

    RunResult run(String message, String threadId, AgentHitlMode mode, boolean resumeFromCheckpoint) {
        String effectiveThread = ensureThreadId(threadId);
        RunnableConfig runnableConfig = RunnableConfig.builder().threadId(effectiveThread).build();
        Map<String, Object> input = resumeFromCheckpoint
                ? null
                : Map.of(MessagesState.MESSAGES_STATE, List.of(new UserMessage(message)));

        log.info("Agent HITL run: threadId={}, mode={}, resume={}", effectiveThread, mode, resumeFromCheckpoint);
        Optional<String> reply = executeGraphLoop(input, runnableConfig, mode, effectiveThread, message);
        if (reply.isEmpty()) {
            return new RunResult("error", effectiveThread, failureReply("Agent produced no reply.", message), message, null, null, null);
        }
        String cleaned = AgentReplySanitizer.forUser(reply.get());
        if (AgentReplySanitizer.isThinkingOnlyFailure(cleaned)) {
            return RunResult.completed(effectiveThread, message, cleaned);
        }
        if (mode.replyReview()) {
            return RunResult.awaitingReply(effectiveThread, message, cleaned);
        }
        return RunResult.completed(effectiveThread, message, cleaned);
    }

    RunResult resumeToolApproval(
            String threadId, AgentEx.ApprovalState decision, AgentHitlMode mode, String originalMessage) {
        String effectiveThread = ensureThreadId(threadId);
        RunnableConfig runnableConfig = RunnableConfig.builder().threadId(effectiveThread).build();
        try {
            runnableConfig = agentGraph.updateState(
                    runnableConfig,
                    Map.of(AgentEx.APPROVAL_RESULT_PROPERTY, decision.name()));
        }
        catch (Exception ex) {
            throw new IllegalStateException("Failed to update graph state for HITL resume: " + ex.getMessage(), ex);
        }
        Optional<String> reply =
                executeGraphLoop(null, runnableConfig, mode, effectiveThread, originalMessage);
        if (reply.isEmpty()) {
            return new RunResult(
                    "error",
                    effectiveThread,
                    failureReply("Agent produced no reply after resume.", originalMessage),
                    originalMessage,
                    null,
                    null,
                    null);
        }
        String cleaned = AgentReplySanitizer.forUser(reply.get());
        if (mode.replyReview()) {
            return RunResult.awaitingReply(effectiveThread, originalMessage, cleaned);
        }
        return RunResult.completed(effectiveThread, originalMessage, cleaned);
    }

    RunResult retryAfterReplyRejection(
            String threadId,
            AgentHitlMode mode,
            String originalMessage,
            String rejectedDraft,
            int rejectAttempt,
            int maxAttempts) {
        String effectiveThread = ensureThreadId(threadId);
        RunnableConfig config = RunnableConfig.builder().threadId(effectiveThread).build();
        String draftSnippet = rejectedDraft != null && rejectedDraft.length() > 1200
                ? rejectedDraft.substring(0, 1200) + "…"
                : Objects.toString(rejectedDraft, "");
        String feedback =
                """
                Human reviewer REJECTED your previous customer reply (attempt %d of %d allowed).
                Do not repeat that draft. Call spring_search_runbooks again when runbook evidence may help;
                use other tools only if still relevant. Produce a new concise customer-ready answer."""
                        .formatted(rejectAttempt, maxAttempts);
        if (!draftSnippet.isBlank()) {
            feedback =
                    feedback + "\n\nRejected draft:\n---\n" + draftSnippet.trim() + "\n---";
        }
        try {
            config = agentGraph.updateState(
                    config, Map.of(MessagesState.MESSAGES_STATE, List.of(new UserMessage(feedback))));
        }
        catch (Exception ex) {
            throw new IllegalStateException("Failed to append rejection feedback: " + ex.getMessage(), ex);
        }
        log.info(
                "Agent HITL: reply rejected, re-running graph threadId={} attempt={}/{}",
                effectiveThread,
                rejectAttempt,
                maxAttempts);
        Optional<String> reply = executeGraphLoop(null, config, mode, effectiveThread, originalMessage);
        if (reply.isEmpty()) {
            return new RunResult(
                    "error",
                    effectiveThread,
                    "Agent produced no reply after rejection retry.",
                    originalMessage,
                    null,
                    null,
                    null);
        }
        String cleaned = AgentReplySanitizer.forUser(reply.get());
        if (mode.replyReview()) {
            return RunResult.awaitingReply(effectiveThread, originalMessage, cleaned);
        }
        return RunResult.completed(effectiveThread, originalMessage, cleaned);
    }

    private Optional<String> executeGraphLoop(
            Map<String, Object> input,
            RunnableConfig runnableConfig,
            AgentHitlMode mode,
            String threadId,
            String userMessage) {
        graphFailureReason.remove();
        Map<String, Object> nextInput = input;
        RunnableConfig config = runnableConfig;
        int steps = 0;
        while (steps++ < MAX_HITL_STEPS) {
            var generator = nextInput == null
                    ? agentGraph.stream(GraphInput.resume(), config)
                    : agentGraph.stream(GraphInput.args(nextInput), config);

            NodeOutput<AgentExecutorEx.State> last;
            try {
                last = generator.stream().reduce((a, b) -> b).orElseThrow();
            }
            catch (Exception ex) {
                log.warn("Agent graph stream failed at step {}: {}", steps, rootCauseMessage(ex), ex);
                graphFailureReason.set(rootCauseMessage(ex));
                return Optional.empty();
            }

            logGraphStep(last, steps, threadId);

            if (last.isEND()) {
                return last.state().lastMessage().map(this::messageText);
            }

            GraphResult graphResult = GraphResult.from(generator);
            if (graphResult.isInterruptionMetadata()) {
                InterruptionMetadata<AgentExecutorEx.State> interruption = graphResult.asInterruptionMetadata();
                String toolName = interruption
                        .state()
                        .toolExecutionRequests()
                        .stream()
                        .findFirst()
                        .map(AssistantMessage.ToolCall::name)
                        .orElse(interruption.nodeId());
                String label = interruption
                        .metadata("label")
                        .map(Object::toString)
                        .orElse("Approve tool " + toolName + "?");
                if (mode.toolApproval()) {
                    log.info("Agent HITL: pausing for tool approval threadId={} tool={}", threadId, toolName);
                    throw new AgentHitlToolPauseException(threadId, userMessage, label, toolName);
                }
                log.info("Agent HITL: auto-approving tool {} (mode={})", toolName, mode);
                try {
                    config = agentGraph.updateState(
                            config,
                            Map.of(AgentEx.APPROVAL_RESULT_PROPERTY, AgentEx.ApprovalState.APPROVED.name()));
                }
                catch (Exception ex) {
                    log.warn("Agent HITL auto-approve failed: {}", ex.toString());
                    return Optional.empty();
                }
                nextInput = null;
                continue;
            }
            nextInput = null;
        }
        log.warn("Agent HITL: exceeded max steps {}", MAX_HITL_STEPS);
        return Optional.empty();
    }

    private void logGraphStep(NodeOutput<AgentExecutorEx.State> last, int step, String threadId) {
        var pending = last.state().toolExecutionRequests();
        if (!pending.isEmpty()) {
            String names = pending.stream().map(AssistantMessage.ToolCall::name).reduce((a, b) -> a + ", " + b).orElse("-");
            log.info("Agent graph step={} threadId={} node={} pendingToolCalls=[{}]",
                    step, threadId, last.node(), names);
            for (AssistantMessage.ToolCall call : pending) {
                log.debug("Agent graph tool call id={} name={} args={}", call.id(), call.name(), call.arguments());
            }
        }
        else {
            log.debug("Agent graph step={} threadId={} node={} (no pending tools)", step, threadId, last.node());
        }
    }

    private String messageText(Message msg) {
        return msg.getText() != null ? msg.getText() : msg.toString();
    }

    private String failureReply(String headline, String userMessage) {
        String detail = graphFailureReason.get();
        graphFailureReason.remove();
        if (detail == null || detail.isBlank()) {
            return headline;
        }
        log.warn("Agent run failed for message ({} chars): {}", userMessage != null ? userMessage.length() : 0, detail);
        return headline + " (" + detail + ")";
    }

    private static String rootCauseMessage(Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String msg = root.getMessage();
        return msg != null && !msg.isBlank() ? msg : root.toString();
    }

    static final class AgentHitlToolPauseException extends RuntimeException {
        final String threadId;
        final String userMessage;
        final String label;
        final String toolName;

        AgentHitlToolPauseException(String threadId, String userMessage, String label, String toolName) {
            super("awaiting_tool_approval");
            this.threadId = threadId;
            this.userMessage = userMessage;
            this.label = label;
            this.toolName = toolName;
        }
    }
}