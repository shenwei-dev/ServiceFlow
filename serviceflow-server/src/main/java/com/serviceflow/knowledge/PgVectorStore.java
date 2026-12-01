package com.serviceflow.knowledge;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;





public class PgVectorStore implements KnowledgeVectorStore {

    private static final Logger log = LoggerFactory.getLogger(PgVectorStore.class);
    private static final String TABLE = "sf_knowledge_embedding";

    private final KnowledgeProperties properties;
    private volatile HikariDataSource dataSource;
    private volatile boolean initialized;

    public PgVectorStore(KnowledgeProperties properties) {
        this.properties = properties;
    }

    @Override
    public void replaceDocument(long documentId, VectorMetadata metadata,
                                List<ChunkVector> vectors) {
        ensureInitialized();
        String deleteSql = "DELETE FROM " + TABLE + " WHERE document_id = ?";
        String insertSql = "INSERT INTO " + TABLE + " (chunk_id, document_id, doc_type,"
                + " region_code, category, product_model_id, embedding_model, embedding, updated_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS vector), now())"
                + " ON CONFLICT (chunk_id) DO UPDATE SET document_id = EXCLUDED.document_id,"
                + " doc_type = EXCLUDED.doc_type, region_code = EXCLUDED.region_code,"
                + " category = EXCLUDED.category, product_model_id = EXCLUDED.product_model_id,"
                + " embedding_model = EXCLUDED.embedding_model, embedding = EXCLUDED.embedding,"
                + " updated_at = now()";
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement delete = connection.prepareStatement(deleteSql)) {
                delete.setLong(1, documentId);
                delete.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement(insertSql)) {
                for (ChunkVector vector : vectors) {
                    insert.setLong(1, vector.chunkId());
                    insert.setLong(2, documentId);
                    insert.setString(3, metadata.docType());
                    insert.setString(4, metadata.regionCode());
                    insert.setString(5, metadata.category());
                    if (metadata.productModelId() == null) {
                        insert.setNull(6, java.sql.Types.BIGINT);
                    } else {
                        insert.setLong(6, metadata.productModelId());
                    }
                    insert.setString(7, metadata.embeddingModel());
                    insert.setString(8, toLiteral(vector.vector()));
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            connection.commit();
        } catch (SQLException ex) {
            log.error("pgvector replaceDocument failed, documentId={}", documentId, ex);
            throw unavailable();
        }
    }

    @Override
    public List<VectorMatch> search(float[] query, String embeddingModel, String docType, int limit) {
        ensureInitialized();
        StringBuilder sql = new StringBuilder("SELECT chunk_id, document_id,"
                + " 1 - (embedding <=> CAST(? AS vector)) AS score FROM " + TABLE
                + " WHERE embedding_model = ?");
        if (docType != null) {
            sql.append(" AND doc_type = ?");
        }
        sql.append(" ORDER BY embedding <=> CAST(? AS vector) LIMIT ?");
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            String literal = toLiteral(query);
            int index = 1;
            statement.setString(index++, literal);
            statement.setString(index++, embeddingModel);
            if (docType != null) {
                statement.setString(index++, docType);
            }
            statement.setString(index++, literal);
            statement.setInt(index, Math.max(1, limit));
            List<VectorMatch> matches = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    double score = rs.getDouble("score");
                    if (Double.isFinite(score)) {
                        matches.add(new VectorMatch(rs.getLong("chunk_id"),
                                rs.getLong("document_id"), score));
                    }
                }
            }
            return matches;
        } catch (SQLException ex) {
            log.error("pgvector search failed", ex);
            throw unavailable();
        }
    }

    @Override
    public void deleteDocument(long documentId) {
        ensureInitialized();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM " + TABLE + " WHERE document_id = ?")) {
            statement.setLong(1, documentId);
            statement.executeUpdate();
        } catch (SQLException ex) {
            log.error("pgvector deleteDocument failed, documentId={}", documentId, ex);
            throw unavailable();
        }
    }

    private synchronized void ensureInitialized() {
        if (initialized) {
            return;
        }
        KnowledgeProperties.Pgvector config = properties.getPgvector();
        if (config.getUrl() == null || config.getUrl().isBlank()) {
            throw new ServiceFlowException(ErrorCode.KNOWLEDGE_UNAVAILABLE,
                    "知识库向量存储未配置：请设置 SF_KNOWLEDGE_DB_URL");
        }
        HikariConfig hikari = new HikariConfig();
        hikari.setJdbcUrl(config.getUrl());
        hikari.setUsername(config.getUsername());
        hikari.setPassword(config.getPassword());
        hikari.setMaximumPoolSize(5);
        hikari.setMinimumIdle(0);
        hikari.setConnectionTimeout(3000);
        hikari.setValidationTimeout(1000);
        hikari.setInitializationFailTimeout(-1);
        hikari.setPoolName("knowledge-pgvector");
        HikariDataSource created;
        try {
            created = new HikariDataSource(hikari);
        } catch (RuntimeException ex) {
            log.error("pgvector Hikari 初始化失败", ex);
            throw unavailable();
        }
        try (Connection connection = created.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS vector");
            statement.execute("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                    + " chunk_id BIGINT PRIMARY KEY,"
                    + " document_id BIGINT NOT NULL,"
                    + " doc_type VARCHAR(32) NOT NULL,"
                    + " region_code VARCHAR(32),"
                    + " category VARCHAR(64),"
                    + " product_model_id BIGINT,"
                    + " embedding_model VARCHAR(96) NOT NULL,"
                    + " embedding vector NOT NULL,"
                    + " updated_at TIMESTAMPTZ NOT NULL DEFAULT now())");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_sf_knowledge_embedding_doc"
                    + " ON " + TABLE + " (document_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_sf_knowledge_embedding_model"
                    + " ON " + TABLE + " (embedding_model)");
            dataSource = created;
            initialized = true;
        } catch (SQLException | RuntimeException ex) {
            created.close();
            log.error("pgvector initialization failed", ex);
            throw unavailable();
        }
    }

    private static ServiceFlowException unavailable() {
        return new ServiceFlowException(ErrorCode.KNOWLEDGE_UNAVAILABLE,
                "知识库向量存储不可用，请确认 pgvector 已启动");
    }

    private static String toLiteral(float[] vector) {
        StringBuilder builder = new StringBuilder(vector.length * 8 + 2);
        builder.append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(Float.toString(vector[i]));
        }
        builder.append(']');
        return builder.toString();
    }

    @PreDestroy
    public void close() {
        if (dataSource != null) {
            dataSource.close();
        }
    }
}