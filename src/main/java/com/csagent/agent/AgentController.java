package com.csagent.agent;

import java.util.LinkedHashMap;
import java.util.Map;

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
@RequestMapping("/api/agent")
public class AgentController {

    private static final Logger log = LoggerFactory.getLogger(AgentController.class);

    private final AgentGraphRunner graphRunner;
    private final AgentHitlReplyStore replyStore;
    private final AgentGroundingEnforcer groundingEnforcer;
    private final boolean hitlEnabled;
    private final boolean strictGrounding;
    private final AgentHitlRejectCounter rejectCounter;

    public AgentController(
            AgentGraphRunner graphRunner,
            AgentHitlReplyStore replyStore,
            AgentGroundingEnforcer groundingEnforcer,
            AgentHitlRejectCounter rejectCounter,
            @Value("${app.agent.hitl.enabled:true}") boolean hitlEnabled,
            @Value("${app.agent.strict-grounding:true}") boolean strictGrounding) {
        this.graphRunner = graphRunner;
        this.replyStore = replyStore;
        this.groundingEnforcer = groundingEnforcer;
        this.rejectCounter = rejectCounter;
        this.hitlEnabled = hitlEnabled;
        this.strictGrounding = strictGrounding;
    }

    @GetMapping
    public Map<String, Object> runGet(
            @RequestParam(value = "message", defaultValue = "What steps for a player disconnect during a match?")
                    String message,
            @RequestParam(value = "threadId", required = false) String threadId,
            @RequestParam(value = "hitl", defaultValue = "off") String hitl) {
        return run(message, threadId, hitl);
    }

    @PostMapping
    public Map<String, Object> runPost(@RequestBody(required = false) AgentChatRequest request) {
        String message = request != null && request.message() != null && !request.message().isBlank()
                ? request.message()
                : "What steps for a player disconnect during a match?";
        String threadId = request != null ? request.threadId() : null;
        String hitl = request != null && request.hitl() != null && !request.hitl().isBlank()
                ? request.hitl()
                : "off";
        return run(message, threadId, hitl);
    }

    private Map<String, Object> run(String message, String threadId, String hitl) {
        AgentHitlMode mode = hitlEnabled ? AgentHitlMode.parse(hitl) : AgentHitlMode.OFF;
        if (!hitlEnabled && !"off".equalsIgnoreCase(hitl)) {
            log.warn("app.agent.hitl.enabled=false — ignoring hitl={} and using OFF", hitl);
        }
        String effectiveThread = graphRunner.ensureThreadId(threadId);
        rejectCounter.reset(effectiveThread);
        log.info("Agent chat step: question received ({} chars), threadId={}, hitl={}: {}",
                message.length(), effectiveThread, mode, preview(message, 200));
        long start = System.currentTimeMillis();

        log.info("Agent chat step: LangGraph invoke (HITL mode={})", mode);
        AgentGraphRunner.RunResult result;
        try {
            result = graphRunner.run(message, effectiveThread, mode, false);
        }
        catch (AgentGraphRunner.AgentHitlToolPauseException pause) {
            if (mode.toolApproval()) {
                result = AgentGraphRunner.RunResult.awaitingTool(
                        pause.threadId, pause.userMessage, pause.label, pause.toolName);
            }
            else {
                log.info("Agent chat step: auto-resuming tool {} (hitl disabled)", pause.toolName);
                result = graphRunner.resumeToolApproval(
                        pause.threadId, AgentEx.ApprovalState.APPROVED, mode, pause.userMessage);
            }
        }

        if ("awaiting_reply_review".equals(result.status())) {
            replyStore.put(result.threadId(), result.message(), result.reply());
        }

        if (strictGrounding && "completed".equals(result.status()) && result.reply() != null) {
            String grounded = groundingEnforcer.enforce(message, result.reply());
            if (!grounded.equals(result.reply())) {
                result = AgentGraphRunner.RunResult.completed(result.threadId(), result.message(), grounded);
            }
        }

        log.info("Agent chat step: complete in {} ms — status={} reply ({} chars)",
                System.currentTimeMillis() - start,
                result.status(),
                result.reply() != null ? result.reply().length() : 0);
        return toMap(result);
    }

    private static Map<String, Object> toMap(AgentGraphRunner.RunResult result) {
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
        return map;
    }

    public record AgentChatRequest(String message, String threadId, String hitl) {
    }

    private static String preview(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= maxLen) {
            return normalized;
        }
        return normalized.substring(0, maxLen) + "…";
    }
}