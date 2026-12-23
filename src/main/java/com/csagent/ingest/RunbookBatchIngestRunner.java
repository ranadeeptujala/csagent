package com.csagent.ingest;

import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.csagent.rag.RagService;
import com.csagent.rag.S3RunbookIngestService;

/**
 * EKS Job: --spring.profiles.active=ingest --app.rag.ingest-mode=s3|dir
 */
@Component
@Profile("ingest")
public class RunbookBatchIngestRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RunbookBatchIngestRunner.class);

    private final RagService ragService;

    private final S3RunbookIngestService s3IngestService;

    private final ApplicationContext context;

    @Value("${app.rag.ingest-mode:s3}")
    private String ingestMode;

    @Value("${app.rag.ingest-dir:}")
    private String ingestDir;

    @Value("${app.rag.ingest-domain:general}")
    private String domain;

    @Value("${app.rag.ingest-doc-type:runbook}")
    private String docType;

    public RunbookBatchIngestRunner(
            RagService ragService, S3RunbookIngestService s3IngestService, ApplicationContext context) {
        this.ragService = ragService;
        this.s3IngestService = s3IngestService;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        log.info("Batch ingest starting: mode={}, domain={}, docType={}", ingestMode, domain, docType);
        int chunks;
        if ("dir".equalsIgnoreCase(ingestMode)) {
            if (ingestDir == null || ingestDir.isBlank()) {
                log.error("app.rag.ingest-dir required for ingest-mode=dir");
                SpringApplication.exit(context, () -> 1);
                return;
            }
            Path dir = Path.of(ingestDir);
            if (!Files.isDirectory(dir)) {
                log.error("Directory not found: {}", dir);
                SpringApplication.exit(context, () -> 1);
                return;
            }
            log.info("Batch ingest step: reading directory {}", dir);
            chunks = ragService.ingestDirectory(dir, domain, docType);
        }
        else {
            log.info("Batch ingest step: reading S3 bucket");
            chunks = s3IngestService.ingestAllFromS3(domain, docType);
        }
        log.info("Batch ingest complete: {} chunks", chunks);
        SpringApplication.exit(context, () -> 0);
    }
}