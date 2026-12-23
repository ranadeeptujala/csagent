package com.csagent.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.csagent.config.ChatProviderConditions.OnRagEnabled;

@Component
@OnRagEnabled
@ConditionalOnExpression(
        "'${app.rag.seed-on-startup:false}'.equalsIgnoreCase('true') "
                + "&& '${app.rag.vector-store:pgvector}'.equalsIgnoreCase('pgvector')")
public class RagStartupSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RagStartupSeeder.class);

    private final RagService ragService;

    private final JdbcTemplate ragJdbcTemplate;

    private final String tableName;

    public RagStartupSeeder(
            RagService ragService,
            @Qualifier("ragJdbcTemplate") JdbcTemplate ragJdbcTemplate,
            @Value("${spring.ai.vectorstore.pgvector.table-name:runbook_chunks}") String tableName) {
        this.ragService = ragService;
        this.ragJdbcTemplate = ragJdbcTemplate;
        this.tableName = tableName;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        log.info("Startup seed step: checking pgvector table {} for existing vectors", tableName);
        if (tableHasRows()) {
            log.info("Startup seed skipped: {} already has vectors", tableName);
            return;
        }
        log.info("Startup seed step: empty table — loading classpath:runbooks/");
        int chunks = ragService.ingestClasspathDocuments();
        log.info("Startup seed complete: {} chunks indexed into {}", chunks, tableName);
    }

    private boolean tableHasRows() {
        try {
            Integer count = ragJdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM " + tableName, Integer.class);
            return count != null && count > 0;
        }
        catch (DataAccessException ex) {
            log.debug("Startup seed: table {} not ready yet ({})", tableName, ex.getMessage());
            return false;
        }
    }
}