package com.csagent.rag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import com.csagent.config.ChatProviderConditions.OnRagEnabled;
import org.springframework.util.StreamUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
@OnRagEnabled
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    private final VectorStore vectorStore;

    private final TokenTextSplitter textSplitter;

    private final ObjectProvider<RunbookSearchService> runbookSearchService;

    public RagService(
            VectorStore vectorStore,
            ObjectProvider<RunbookSearchService> runbookSearchService,
            @Value("${app.rag.chunk-size:800}") int chunkSize,
            @Value("${app.rag.chunk-overlap:100}") int chunkOverlap) {
        this.vectorStore = vectorStore;
        this.runbookSearchService = runbookSearchService;
        this.textSplitter = TokenTextSplitter.builder()
                .withChunkSize(chunkSize)
                .withMinChunkSizeChars(chunkOverlap)
                .build();
    }

    public int ingestText(String text, String source, Map<String, Object> extraMetadata) {
        log.info("Ingest text step: split+embed source={}", source);
        Map<String, Object> metadata = baseMetadata(source, "text", extraMetadata);
        List<Document> chunks = textSplitter.apply(List.of(new Document(text, metadata)));
        log.info("Ingest text step: {} chunks from source={}", chunks.size(), source);
        replaceChunksForSource(source, chunks);
        log.info("Ingest text step: wrote {} vectors to store for source={}", chunks.size(), source);
        return chunks.size();
    }

    public int ingestPdf(MultipartFile file, String domain, String docType) throws IOException {
        String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unknown";
        log.info("Ingest PDF step: staging upload file={}", fileName);
        Path temp = Files.createTempFile("runbook-", ".pdf");
        try {
            file.transferTo(temp);
            return ingestPdfPath(temp, fileName, domain, docType, Map.of());
        }
        finally {
            Files.deleteIfExists(temp);
        }
    }

    public int ingestPdfPath(Path pdfPath, String sourceName, String domain, String docType, Map<String, Object> extra) {
        String source = sourceName != null ? sourceName : pdfPath.getFileName().toString();
        log.info("Ingest PDF path step: source={}, domain={}, docType={}", source, domain, docType);
        Map<String, Object> meta = new HashMap<>(extra);
        if (domain != null && !domain.isBlank()) {
            meta.put("domain", domain);
        }
        if (docType != null && !docType.isBlank()) {
            meta.put("doc_type", docType);
        }

        PagePdfDocumentReader reader = new PagePdfDocumentReader(
                "file:" + pdfPath.toAbsolutePath(),
                PdfDocumentReaderConfig.builder().withPagesPerDocument(1).build());

        List<Document> pages = reader.read();
        log.info("Ingest PDF step: read {} pages from source={}", pages.size(), source);
        for (Document page : pages) {
            page.getMetadata().putAll(baseMetadata(source, "pdf", meta));
        }

        List<Document> chunks = textSplitter.apply(pages);
        log.info("Ingest PDF step: {} chunks from source={}", chunks.size(), source);
        replaceChunksForSource(source, chunks);
        log.info("Ingest PDF step: wrote {} vectors for source={}", chunks.size(), source);
        return chunks.size();
    }

    public int ingestClasspathDocuments() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath:runbooks/*.{txt,pdf}");
        log.info("Seed/ingest classpath step: found {} runbook resources", resources.length);
        int totalChunks = 0;
        for (Resource resource : resources) {
            String filename = resource.getFilename() != null ? resource.getFilename() : "unknown";
            log.info("Seed/ingest classpath step: processing {}", filename);
            if (filename.endsWith(".pdf")) {
                Path temp = Files.createTempFile("classpath-runbook-", ".pdf");
                try {
                    Files.write(temp, resource.getContentAsByteArray());
                    int fileChunks = ingestPdfPath(
                            temp, "classpath:runbooks/" + filename, "general", "runbook", Map.of());
                    totalChunks += fileChunks;
                    log.info("Seed/ingest classpath step: {} indexed {} chunks", filename, fileChunks);
                }
                finally {
                    Files.deleteIfExists(temp);
                }
            }
            else {
                String content = StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
                String docId = UUID.nameUUIDFromBytes(("classpath:runbooks/" + filename).getBytes(StandardCharsets.UTF_8))
                        .toString();
                Document document = Document.builder()
                        .id(docId)
                        .text(content)
                        .metadata("source", filename)
                        .metadata("format", "txt")
                        .metadata("domain", "general")
                        .metadata("doc_type", "runbook")
                        .build();
                List<Document> chunks = textSplitter.apply(List.of(document));
                replaceChunksForSource(filename, chunks);
                totalChunks += chunks.size();
                log.info("Seed/ingest classpath step: {} indexed {} chunks", filename, chunks.size());
            }
        }
        log.info("Seed/ingest classpath step: total {} chunks", totalChunks);
        return totalChunks;
    }

    public int ingestDirectory(Path directory, String domain, String docType) throws IOException {
        log.info("Ingest directory step: path={}, domain={}, docType={}", directory, domain, docType);
        int total = 0;
        try (Stream<Path> paths = Files.list(directory)) {
            for (Path pdf : paths.filter(p -> p.toString().toLowerCase().endsWith(".pdf")).toList()) {
                log.info("Ingest directory step: processing {}", pdf.getFileName());
                int chunks = ingestPdfPath(pdf, pdf.getFileName().toString(), domain, docType, Map.of());
                total += chunks;
                log.info("Ingest directory step: {} indexed {} chunks", pdf.getFileName(), chunks);
            }
        }
        log.info("Ingest directory step: total {} chunks", total);
        return total;
    }

    private void replaceChunksForSource(String source, List<Document> chunks) {
        if (source != null && !source.isBlank()) {
            var filters = new FilterExpressionBuilder();
            vectorStore.delete(filters.eq("source", source).build());
            log.info("Ingest replace step: removed prior vectors for source={}", source);
        }
        if (chunks != null && !chunks.isEmpty()) {
            vectorStore.add(chunks);
        }
        RunbookSearchService search = runbookSearchService.getIfAvailable();
        if (search != null) {
            search.invalidateCache();
        }
    }

    private static Map<String, Object> baseMetadata(String source, String format, Map<String, Object> extra) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("source", source);
        metadata.put("format", format);
        extra.forEach(metadata::putIfAbsent);
        return metadata;
    }
}