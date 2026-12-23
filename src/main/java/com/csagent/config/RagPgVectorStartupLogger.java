package com.csagent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.csagent.config.ChatProviderConditions.OnRagEnabled;

@Component
@OnRagEnabled
@ConditionalOnProperty(name = "app.rag.vector-store", havingValue = "pgvector", matchIfMissing = true)
public class RagPgVectorStartupLogger implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RagPgVectorStartupLogger.class);

    @Override
    public void run(ApplicationArguments args) {
        log.info(
                "RAG vector store=pgvector jdbc={} table={} dimensions={}",
                maskJdbc(url),
                table,
                dimensions);
    }

    @Value("${app.rag.pgvector.url}")
    private String url;

    @Value("${spring.ai.vectorstore.pgvector.table-name:runbook_chunks}")
    private String table;

    @Value("${app.rag.embedding-dimensions:1024}")
    private int dimensions;

    private static String maskJdbc(String jdbcUrl) {
        if (jdbcUrl == null) {
            return "";
        }
        return jdbcUrl.replaceAll("password=[^&]*", "password=***");
    }
}