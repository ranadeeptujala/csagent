package com.csagent.rag;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * pgvector runbook similarity search. Cached in Redis when {@code app.cache.runbooks.enabled=true}.
 * Player balance is not cached — always real-time.
 */
@Service
@ConditionalOnProperty(name = "app.rag.enabled", havingValue = "true", matchIfMissing = true)
public class RunbookSearchService {

    private static final String CACHE_NAME = "runbooks";
    /** Stable string for Loki/Grafana: {@code |= "Redis runbook cache"} */
    static final String REDIS_LOG_PREFIX = "Redis runbook cache";

    private static final Logger log = LoggerFactory.getLogger(RunbookSearchService.class);

    private final VectorStore vectorStore;
    private final CacheManager cacheManager;
    private final Environment environment;

    public RunbookSearchService(VectorStore vectorStore, CacheManager cacheManager, Environment environment) {
        this.vectorStore = vectorStore;
        this.cacheManager = cacheManager;
        this.environment = environment;
    }

    public String search(String query, String domain) {
        boolean caching = Boolean.TRUE.equals(
                environment.getProperty("app.cache.runbooks.enabled", Boolean.class, false));
        String cacheKey = cacheKey(query, domain);

        if (caching) {
            Cache cache = cacheManager.getCache(CACHE_NAME);
            if (cache != null) {
                Cache.ValueWrapper hit = cache.get(cacheKey);
                if (hit != null && hit.get() != null) {
                    log.info("{} HIT query={}, domain={}", REDIS_LOG_PREFIX, query, domain);
                    return (String) hit.get();
                }
                log.info("{} MISS query={}, domain={} — pgvector embed+ANN", REDIS_LOG_PREFIX, query, domain);
            } else {
                log.warn("{} enabled but cache '{}' missing — skipping Redis", REDIS_LOG_PREFIX, CACHE_NAME);
            }
        }

        String result = searchUncached(query, domain);

        if (caching) {
            Cache cache = cacheManager.getCache(CACHE_NAME);
            if (cache != null) {
                cache.put(cacheKey, result);
                log.info("{} STORE query={}, domain={}, resultChars={}", REDIS_LOG_PREFIX, query, domain, result.length());
            }
        }
        return result;
    }

    public void invalidateCache() {
        try {
            Cache cache = cacheManager.getCache(CACHE_NAME);
            if (cache != null) {
                cache.clear();
                log.info("{} CLEAR after index update", REDIS_LOG_PREFIX);
            }
        }
        catch (RuntimeException ex) {
            log.warn("{} CLEAR failed after index update: {}", REDIS_LOG_PREFIX, ex.toString());
        }
    }

    private String searchUncached(String query, String domain) {
        String domainFilter = normalizeDomainFilter(domain);
        SearchRequest.Builder builder = SearchRequest.builder()
                .query(query)
                .topK(domainFilter != null ? 12 : 5)
                .similarityThreshold(0.5);
        log.info("Runbook search (pgvector embed+ANN) query={}, domain={}", query, domainFilter != null ? domainFilter : "any");
        List<Document> hits = vectorStore.similaritySearch(builder.build());
        if (domainFilter != null) {
            List<Document> filtered = hits.stream().filter(doc -> domainMatches(doc, domainFilter)).toList();
            if (filtered.isEmpty() && !hits.isEmpty()) {
                log.info("Runbook search: domain={} matched 0 in metadata — using top semantic hits", domainFilter);
                hits = hits.stream().limit(5).toList();
            } else {
                hits = filtered.stream().limit(5).toList();
            }
        }
        log.info("Runbook search: {} hits", hits.size());
        return hits.stream().map(RunbookSearchService::formatHit).collect(Collectors.joining("\n---\n"));
    }

    private static String cacheKey(String query, String domain) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String d = domain == null ? "" : domain.trim().toLowerCase(Locale.ROOT);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((q + '\0' + d).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String formatHit(Document doc) {
        Object source = doc.getMetadata().getOrDefault("source", "unknown");
        Object domain = doc.getMetadata().getOrDefault("domain", "");
        return "[source=" + source + (domain != null && !domain.toString().isBlank() ? ", domain=" + domain : "")
                + "]\n"
                + doc.getText();
    }

    private static String normalizeDomainFilter(String domain) {
        if (!StringUtils.hasText(domain) || "general".equalsIgnoreCase(domain.strip())) {
            return null;
        }
        return domain.strip().toLowerCase(Locale.ROOT);
    }

    private static boolean domainMatches(Document doc, String domainFilter) {
        Object meta = doc.getMetadata().get("domain");
        if (meta == null || meta.toString().isBlank()) {
            return true;
        }
        String stored = meta.toString().strip().toLowerCase(Locale.ROOT);
        return stored.equals(domainFilter) || "general".equals(stored);
    }
}