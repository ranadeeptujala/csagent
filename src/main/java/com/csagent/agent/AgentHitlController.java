package com.csagent.agent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.bsc.langgraph4j.agent.AgentEx;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent/hitl")
public class AgentHitlController {

    private static final Logger log = LoggerFactory.getLogger(AgentHitlController.class);

    private final AgentGraphRunner graphRunner;
    private final AgentHitlReplyStore replyStore;
    private final AgentHitlRejectCounter rejectCounter;
    private final AgentGroundingEnforcer groundingEnforcer;
    private final boolean strictGrounding;

    public AgentHitlController(
            AgentGraphRunner graphRunner,
            AgentHitlReplyStore replyStore,
            AgentHitlRejectCounter rejectCounter,
            AgentGroundingEnforcer groundingEnforcer,
            @Value("${app.agent.strict-grounding:true}") boolean strictGrounding) {
        this.graphRunner = graphRunner;
        this.replyStore = replyStore;
        this.rejectCounter = rejectCounter;
        this.groundingEnforcer = groundingEnforcer;
        this.strictGrounding = strictGrounding;
    }

    @GetMapping("/status")
    public Map<String, Object> status(@RequestParam("threadId") String threadId) {
        String validThreadId = AgentThreadIds.requireValid(threadId);
        var map = new LinkedHashMap<String, Object>();
        map.put("threadId", validThreadId);
        replyStore.get(validThreadId).ifPresentOrElse(
                pending -> {
                    map.put("awaitingReplyReview", true);
                    map.put("draftReply", pending.draftReply());
                    map.put("message", pending.userMessage());
                },
                () -> map.put("awaitingReplyReview", false));
        return map;
    }

    @PostMapping("/resume")
    public Map<String, Object> resume(@RequestBody HitlResumeRequest request) {
        String phase = request.phase() != null ? request.phase().strip().toLowerCase() : "tool";
        String threadId = graphRunner.ensureThreadId(request.threadId());
        AgentHitlMode mode = AgentHitlMode.parse(request.hitlMode() != null ? request.hitlMode() : "full");
        AgentEx.ApprovalState decision = parseDecision(request.decision());
        AgentGraphRunner.RunResult result;

        AgentHitlRejectCounter.Snapshot snapshot = null;

        if (Objects.equals(phase, "reply")) {
            var pending = replyStore
                    .remove(threadId)
                    .orElseThrow(() -> new IllegalArgumentException("No pending reply for threadId=" + threadId));
            try {
                if (decision == AgentEx.ApprovalState.REJECTED) {
                    int attempt = rejectCounter.incrementReplyReject(threadId);
                    int max = rejectCounter.maxRetries();
                    snapshot = new AgentHitlRejectCounter.Snapshot(attempt, max);
                    if (attempt > max) {
                        result = AgentGraphRunner.RunResult.completed(
                                threadId,
                                pending.userMessage(),
                                "Maximum reply rejections (" + max + ") reached for this thread. Escalate manually.");
                    }
                    else {
                        result = graphRunner.retryAfterReplyRejection(
                                threadId, mode, pending.userMessage(), pending.draftReply(), attempt, max);
                        if ("awaiting_reply_review".equals(result.status())) {
                            replyStore.put(threadId, result.message(), result.reply());
                        }
                    }
                }
                else {
                    rejectCounter.reset(threadId);
                    String reply = request.editedReply() != null && !request.editedReply().isBlank()
                            ? request.editedReply().strip()
                            : pending.draftReply();
                    result = AgentGraphRunner.RunResult.completed(threadId, pending.userMessage(), reply);
                }
            }
            catch (RuntimeException ex) {
                replyStore.put(threadId, pending.userMessage(), pending.draftReply());
                throw ex;
            }
        }
        else {
            String message = request.message() != null ? request.message() : "";
            if (decision == AgentEx.ApprovalState.REJECTED) {
                int attempt = rejectCounter.incrementToolReject(threadId);
                int max = rejectCounter.maxRetries();
                snapshot = new AgentHitlRejectCounter.Snapshot(attempt, max);
                if (attempt > max) {
                    return response(
                            applyGrounding(
                                    AgentGraphRunner.RunResult.completed(
                                            threadId,
                                            message,
                                            "Maximum tool rejections (" + max + ") reached for this thread. Escalate manually.")),
                            snapshot);
                }
            }
            try {
                result = graphRunner.resumeToolApproval(threadId, decision, mode, message);
            }
            catch (AgentGraphRunner.AgentHitlToolPauseException pause) {
                result = AgentGraphRunner.RunResult.awaitingTool(
                        pause.threadId, pause.userMessage, pause.label, pause.toolName);
            }
            if ("awaiting_reply_review".equals(result.status())) {
                replyStore.put(threadId, result.message(), result.reply());
            }
            if (decision == AgentEx.ApprovalState.APPROVED && "completed".equals(result.status())) {
                rejectCounter.reset(threadId);
            }
        }

        result = applyGrounding(result);
        log.info("Agent HITL resume: threadId={} phase={} status={}", threadId, phase, result.status());
        return response(result, snapshot);
    }

    private AgentGraphRunner.RunResult applyGrounding(AgentGraphRunner.RunResult result) {
        if (strictGrounding && "completed".equals(result.status()) && result.reply() != null) {
            String grounded = groundingEnforcer.enforce(result.message(), result.reply());
            if (!grounded.equals(result.reply())) {
                return AgentGraphRunner.RunResult.completed(result.threadId(), result.message(), grounded);
            }
        }
        return result;
    }

    private static AgentEx.ApprovalState parseDecision(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("decision must be APPROVED or REJECTED");
        }
        String decision = raw.strip();
        if ("REJECTED".equalsIgnoreCase(decision)) {
            return AgentEx.ApprovalState.REJECTED;
        }
        if ("APPROVED".equalsIgnoreCase(decision)) {
            return AgentEx.ApprovalState.APPROVED;
        }
        throw new IllegalArgumentException("decision must be APPROVED or REJECTED");
    }

    static Map<String, Object> response(AgentGraphRunner.RunResult result) {
        return response(result, null);
    }

    static Map<String, Object> response(AgentGraphRunner.RunResult result, AgentHitlRejectCounter.Snapshot snapshot) {
        var map = new LinkedHashMap<String, Object>();
        map.put("status", result.status());
        map.put("threadId", result.threadId());
        map.put("message", result.message());
        if (result.reply() != null) {
            map.put("reply", result.reply());
        }
        if (result.approvalType() != null) {
            map.put("approvalType", result.approvalType());
        }
        if (result.label() != null) {
            map.put("label", result.label());
        }
        if (result.toolName() != null) {
            map.put("toolName", result.toolName());
        }
        if (snapshot != null) {
            map.put("rejectAttempt", snapshot.attempt());
            map.put("maxRejectRetries", snapshot.max());
        }
        return map;
    }

    public record HitlResumeRequest(
            String threadId,
            String decision,
            String phase,
            String editedReply,
            String message,
            String hitlMode) {
    }
}
