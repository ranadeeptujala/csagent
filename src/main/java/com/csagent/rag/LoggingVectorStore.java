package com.csagent.rag;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

/**
 * Logs per-hit similarity scores after {@link VectorStore#similaritySearch(SearchRequest)}.
 */
public final class LoggingVectorStore implements VectorStore {

    private static final Logger log = LoggerFactory.getLogger(LoggingVectorStore.class);

    private final VectorStore delegate;

    public LoggingVectorStore(VectorStore delegate) {
        this.delegate = delegate;
    }

    @Override
    public List<Document> similaritySearch(SearchRequest request) {
        List<Document> hits = delegate.similaritySearch(request);
        log.info(
                "pgvector similarity search queryChars={} topK={} threshold={} hits={}",
                request.getQuery() != null ? request.getQuery().length() : 0,
                request.getTopK(),
                request.getSimilarityThreshold(),
                hits.size());
        for (int i = 0; i < hits.size(); i++) {
            Document doc = hits.get(i);
            Object source = doc.getMetadata().getOrDefault("source", "unknown");
            Object domain = doc.getMetadata().get("domain");
            log.info(
                    "pgvector hit rank={} score={} source={} domain={} textChars={}",
                    i + 1,
                    formatScore(doc),
                    source,
                    domain != null ? domain : "",
                    doc.getText() != null ? doc.getText().length() : 0);
        }
        return hits;
    }

    @Override
    public void add(List<Document> documents) {
        delegate.add(documents);
    }

    @Override
    public void delete(List<String> idList) {
        delegate.delete(idList);
    }

    @Override
    public void delete(Filter.Expression filterExpression) {
        delegate.delete(filterExpression);
    }

    private static String formatScore(Document doc) {
        Double score = doc.getScore();
        if (score != null) {
            return String.format(Locale.ROOT, "%.4f", score);
        }
        Map<String, Object> meta = doc.getMetadata();
        if (meta != null) {
            for (String key : List.of("similarity", "score", "distance")) {
                Object value = meta.get(key);
                if (value instanceof Number number) {
                    return key + "=" + String.format(Locale.ROOT, "%.4f", number.doubleValue());
                }
            }
        }
        return "n/a";
    }
}