package com.csagent.rag;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.csagent.agent.AgentGroundingEnforcer;
import com.csagent.config.ChatProviderConditions.OnRagEnabled;

@RestController
@RequestMapping("/api/rag")
@OnRagEnabled
public class RagController {

    private static final Logger log = LoggerFactory.getLogger(RagController.class);

    private final ChatClient ragChatClient;

    private final RagService ragService;

    private final S3RunbookIngestService s3IngestService;
    private final AgentGroundingEnforcer groundingEnforcer;

    public RagController(
            @Qualifier("ragChatClient") ChatClient ragChatClient,
            RagService ragService,
            S3RunbookIngestService s3IngestService,
            AgentGroundingEnforcer groundingEnforcer) {
        this.ragChatClient = ragChatClient;
        this.ragService = ragService;
        this.s3IngestService = s3IngestService;
        this.groundingEnforcer = groundingEnforcer;
    }

    @GetMapping("/chat")
    public Map<String, String> ragChat(
            @RequestParam(value = "message", defaultValue = "How do I handle a game disconnect?") String message) {
        log.info("RAG chat step: question received ({} chars): {}", message.length(), preview(message, 200));
        long start = System.currentTimeMillis();
        log.info("RAG chat step: pgvector retrieve (QuestionAnswerAdvisor topK=6) + chat model");
        ChatResponse chatResponse = ragChatClient.prompt().user(message).call().chatResponse();
        String reply = chatResponse.getResult().getOutput().getText();
        reply = groundingEnforcer.enforce(message, reply != null ? reply : "");
        log.info("RAG chat step: complete in {} ms — reply ({} chars): {}",
                System.currentTimeMillis() - start, reply != null ? reply.length() : 0, preview(reply, 300));
        return Map.of("message", message, "reply", reply != null ? reply : "");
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

    @PostMapping("/ingest")
    public Map<String, Object> ingest(@RequestBody IngestRequest request) {
        int textLen = request.text() != null ? request.text().length() : 0;
        log.info("Ingest text: source={}, textLength={}, metadataKeys={}",
                request.source(), textLen, request.metadataMap().keySet());
        int chunks = ragService.ingestText(request.text(), request.source(), request.metadataMap());
        log.info("Ingest text complete: source={}, chunksIndexed={}", request.source(), chunks);
        return Map.of("chunksIndexed", chunks, "source", request.source());
    }

    @PostMapping(value = "/ingest/pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> ingestPdf(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "domain", defaultValue = "general") String domain,
            @RequestParam(value = "docType", defaultValue = "runbook") String docType) throws Exception {
        String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unknown";
        log.info("Ingest PDF: file={}, sizeBytes={}, domain={}, docType={}",
                fileName, file.getSize(), domain, docType);
        int chunks = ragService.ingestPdf(file, domain, docType);
        log.info("Ingest PDF complete: file={}, chunksIndexed={}", fileName, chunks);
        return Map.of(
                "chunksIndexed", chunks,
                "fileName", file.getOriginalFilename() != null ? file.getOriginalFilename() : "unknown",
                "domain", domain,
                "docType", docType);
    }

    @PostMapping("/ingest/s3")
    public Map<String, Object> ingestFromS3(
            @RequestParam(value = "domain", defaultValue = "") String domain,
            @RequestParam(value = "docType", defaultValue = "runbook") String docType) {
        log.info("Ingest S3: domain={}, docType={}", domain, docType);
        int chunks = s3IngestService.ingestAllFromS3(domain, docType);
        log.info("Ingest S3 complete: chunksIndexed={}", chunks);
        return Map.of("chunksIndexed", chunks, "source", "s3");
    }

    @PostMapping("/seed")
    public Map<String, Object> seedFromClasspath() throws Exception {
        log.info("Seed from classpath:runbooks/* starting");
        int chunks = ragService.ingestClasspathDocuments();
        log.info("Seed from classpath complete: chunksIndexed={}", chunks);
        return Map.of("chunksIndexed", chunks, "source", "classpath:runbooks/*");
    }

    public record IngestRequest(String text, String source, Map<String, String> metadata) {
        public IngestRequest {
            if (source == null || source.isBlank()) {
                source = "api";
            }
        }

        Map<String, Object> metadataMap() {
            if (metadata == null) {
                return Map.of();
            }
            return Map.copyOf(metadata);
        }
    }
}