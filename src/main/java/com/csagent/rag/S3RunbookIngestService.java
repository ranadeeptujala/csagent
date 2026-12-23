package com.csagent.rag;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.csagent.config.ChatProviderConditions.OnRagEnabled;
import org.springframework.util.StringUtils;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.S3Object;

@Service
@OnRagEnabled
public class S3RunbookIngestService {

    private static final Logger log = LoggerFactory.getLogger(S3RunbookIngestService.class);

    private final S3Client s3Client;

    private final RagService ragService;

    private final String bucket;

    private final String prefix;

    public S3RunbookIngestService(
            S3Client s3Client,
            RagService ragService,
            @Value("${app.s3.runbooks-bucket:}") String bucket,
            @Value("${app.s3.runbooks-prefix:runbooks/}") String prefix) {
        this.s3Client = s3Client;
        this.ragService = ragService;
        this.bucket = bucket;
        this.prefix = prefix.endsWith("/") ? prefix : prefix + "/";
    }

    public boolean isConfigured() {
        return StringUtils.hasText(bucket);
    }

  /**
     * Lists PDFs under the configured prefix and indexes each into pgvector.
     */
    public int ingestAllFromS3(String domain, String docType) {
        if (!isConfigured()) {
            throw new IllegalStateException("app.s3.runbooks-bucket is not set");
        }
        log.info("S3 ingest step: listing s3://{}/{}", bucket, prefix);
        int totalChunks = 0;
        int pdfCount = 0;
        String token = null;
        do {
            var response = s3Client.listObjectsV2(ListObjectsV2Request.builder()
                    .bucket(bucket)
                    .prefix(prefix)
                    .continuationToken(token)
                    .build());
            for (S3Object object : response.contents()) {
                String key = object.key();
                if (!key.toLowerCase().endsWith(".pdf")) {
                    log.debug("S3 ingest step: skipping non-PDF key={}", key);
                    continue;
                }
                pdfCount++;
                int chunks = ingestSingleKey(key, domain, docType);
                totalChunks += chunks;
                log.info("S3 ingest step: key={} indexed {} chunks", key, chunks);
            }
            token = response.nextContinuationToken();
        }
        while (token != null);
        log.info("S3 ingest complete: s3://{}/{} — {} PDFs, {} chunks", bucket, prefix, pdfCount, totalChunks);
        return totalChunks;
    }

    public int ingestSingleKey(String key, String domain, String docType) {
        log.info("S3 ingest step: download s3://{}/{}", bucket, key);
        Path temp = null;
        try {
            temp = Files.createTempFile("s3-runbook-", ".pdf");
            try (var is = s3Client.getObject(b -> b.bucket(bucket).key(key))) {
                Files.copy(is, temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            Map<String, Object> extra = new HashMap<>();
            extra.put("s3_bucket", bucket);
            extra.put("s3_key", key);
            String domainFromPath = domainFromKey(key);
            String useDomain = StringUtils.hasText(domain) ? domain : domainFromPath;
            return ragService.ingestPdfPath(temp, "s3://" + bucket + "/" + key, useDomain, docType, extra);
        }
        catch (Exception ex) {
            log.error("Failed to ingest s3://{}/{}", bucket, key, ex);
            throw new RuntimeException("S3 ingest failed for key " + key, ex);
        }
        finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                }
                catch (Exception ignored) {
                    // ignore
                }
            }
        }
    }

    private String domainFromKey(String key) {
        String relative = key.startsWith(prefix) ? key.substring(prefix.length()) : key;
        int slash = relative.indexOf('/');
        if (slash > 0) {
            return relative.substring(0, slash);
        }
        return "general";
    }
}