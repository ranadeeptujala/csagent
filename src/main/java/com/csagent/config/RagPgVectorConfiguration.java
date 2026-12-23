package com.csagent.config;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.csagent.config.ChatProviderConditions.OnRagEnabled;
import com.csagent.rag.LoggingVectorStore;
import com.zaxxer.hikari.HikariDataSource;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Runbook RAG in PostgreSQL/pgvector (separate from {@code PLAYER_DB_URL}).
 */
@Configuration
@OnRagEnabled
@ConditionalOnProperty(name = "app.rag.vector-store", havingValue = "pgvector", matchIfMissing = true)
@EnableConfigurationProperties(RagPgVectorProperties.class)
public class RagPgVectorConfiguration {

    private static final Pattern JDBC_DB = Pattern.compile("jdbc:postgresql://[^/]+/([^?]+)");

    @Bean(name = "ragDataSource", destroyMethod = "close")
    @DependsOn("ragPgVectorExtensionInitializer")
    DataSource ragDataSource(RagPgVectorProperties props) {
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(props.url());
        ds.setUsername(props.username());
        ds.setPassword(props.password());
        ds.setMaximumPoolSize(6);
        ds.setPoolName("rag-pgvector-pool");
        return ds;
    }

    @Bean
    RagPgVectorExtensionInitializer ragPgVectorExtensionInitializer(RagPgVectorProperties props) {
        return new RagPgVectorExtensionInitializer(props);
    }

    @Bean(name = "ragJdbcTemplate")
    JdbcTemplate ragJdbcTemplate(@Qualifier("ragDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean
    PgVectorStore pgVectorStore(
            @Qualifier("ragJdbcTemplate") JdbcTemplate jdbcTemplate,
            EmbeddingModel embeddingModel,
            @Value("${spring.ai.vectorstore.pgvector.table-name:runbook_chunks}") String tableName,
            @Value("${spring.ai.vectorstore.pgvector.schema-name:public}") String schemaName,
            @Value("${app.rag.embedding-dimensions:1024}") int dimensions,
            @Value("${spring.ai.vectorstore.pgvector.initialize-schema:true}") boolean initializeSchema,
            @Value("${spring.ai.vectorstore.pgvector.index-type:HNSW}") String indexType) {
        PgVectorStore.PgIndexType pgIndex = "IVFFLAT".equalsIgnoreCase(indexType)
                ? PgVectorStore.PgIndexType.IVFFLAT
                : PgVectorStore.PgIndexType.HNSW;
        return PgVectorStore.builder(jdbcTemplate, embeddingModel)
                .schemaName(schemaName)
                .vectorTableName(tableName)
                .dimensions(dimensions)
                .distanceType(PgVectorStore.PgDistanceType.COSINE_DISTANCE)
                .indexType(pgIndex)
                .initializeSchema(initializeSchema)
                .build();
    }

    @Bean
    VectorStore vectorStore(PgVectorStore pgVectorStore) {
        return new LoggingVectorStore(pgVectorStore);
    }

    static final class RagPgVectorExtensionInitializer {
        RagPgVectorExtensionInitializer(RagPgVectorProperties props) {
            String targetDb = databaseNameFromJdbcUrl(props.url());
            String adminUrl = replaceDatabaseInJdbcUrl(props.url(), "postgres");
            try (HikariDataSource admin = adminPool(adminUrl, props)) {
                ensureDatabaseExists(admin, targetDb);
            }
            catch (SQLException ex) {
                throw illegalPgVectorState(ex);
            }
            try (HikariDataSource ds = adminPool(props.url(), props)) {
                try (Connection conn = ds.getConnection(); var stmt = conn.createStatement()) {
                    stmt.execute("CREATE EXTENSION IF NOT EXISTS vector");
                }
            }
            catch (SQLException ex) {
                throw illegalPgVectorState(ex);
            }
        }

        private static IllegalStateException illegalPgVectorState(SQLException ex) {
            return new IllegalStateException(
                    "pgvector extension required on app.rag.pgvector.url — use image pgvector/pgvector:pg16: "
                            + ex.getMessage(),
                    ex);
        }

        private static HikariDataSource adminPool(String jdbcUrl, RagPgVectorProperties props) {
            HikariDataSource ds = new HikariDataSource();
            ds.setJdbcUrl(jdbcUrl);
            ds.setUsername(props.username());
            ds.setPassword(props.password());
            ds.setMaximumPoolSize(1);
            ds.setPoolName("rag-pgvector-admin");
            return ds;
        }

        private static void ensureDatabaseExists(HikariDataSource admin, String database) throws SQLException {
            if ("postgres".equalsIgnoreCase(database) || "template1".equalsIgnoreCase(database)) {
                return;
            }
            try (Connection conn = admin.getConnection(); var stmt = conn.createStatement()) {
                var rs = stmt.executeQuery(
                        "SELECT 1 FROM pg_database WHERE datname = '" + database.replace("'", "''") + "'");
                if (!rs.next()) {
                    stmt.execute("CREATE DATABASE \"" + database.replace("\"", "\"\"") + "\"");
                }
            }
        }

        static String databaseNameFromJdbcUrl(String jdbcUrl) {
            Matcher m = JDBC_DB.matcher(jdbcUrl);
            if (m.find()) {
                return m.group(1).strip();
            }
            throw new IllegalArgumentException("Cannot parse database from JDBC URL: " + jdbcUrl);
        }

        static String replaceDatabaseInJdbcUrl(String jdbcUrl, String newDatabase) {
            Matcher m = JDBC_DB.matcher(jdbcUrl);
            if (m.find()) {
                return m.replaceFirst("jdbc:postgresql://" + hostPart(jdbcUrl) + "/" + newDatabase);
            }
            throw new IllegalArgumentException("Cannot parse JDBC URL: " + jdbcUrl);
        }

        private static String hostPart(String jdbcUrl) {
            String withoutPrefix = jdbcUrl.substring("jdbc:postgresql://".length());
            int slash = withoutPrefix.indexOf('/');
            String hostPort = slash >= 0 ? withoutPrefix.substring(0, slash) : withoutPrefix;
            int q = hostPort.indexOf('?');
            return q >= 0 ? hostPort.substring(0, q) : hostPort;
        }
    }
}