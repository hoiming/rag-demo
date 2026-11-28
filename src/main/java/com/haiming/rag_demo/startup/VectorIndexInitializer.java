package com.haiming.rag_demo.startup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(prefix = "app.vector-index", name = "auto-create", havingValue = "true", matchIfMissing = true)
public class VectorIndexInitializer {

    private static final Logger log = LoggerFactory.getLogger(VectorIndexInitializer.class);

    private final JdbcTemplate jdbcTemplate;
    private final int embeddingDimensions;

    public VectorIndexInitializer(
            JdbcTemplate jdbcTemplate,
            @Value("${spring.ai.vectorstore.pgvector.dimensions:1536}") int embeddingDimensions
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.embeddingDimensions = embeddingDimensions;
    }

    @EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void ensureIndexes() {
        List<String> statements;
        if (embeddingDimensions <= 2000) {
            statements = List.of(
                    "DROP INDEX IF EXISTS vector_store_content_tsv_idx",
                    "ALTER TABLE vector_store DROP COLUMN IF EXISTS content_tsv",
                    "ALTER TABLE vector_store ADD COLUMN content_tsv tsvector GENERATED ALWAYS AS (to_tsvector('simple', coalesce(metadata->>'lexical_content', content, ''))) STORED",
                    "CREATE INDEX IF NOT EXISTS vector_store_embedding_ivfflat_idx ON vector_store USING ivfflat (embedding vector_cosine_ops) WITH (lists = 100)",
                    "CREATE INDEX IF NOT EXISTS vector_store_content_tsv_idx ON vector_store USING GIN (content_tsv)",
                    "CREATE INDEX IF NOT EXISTS vector_store_status_idx ON vector_store ((metadata->>'status'))",
                    "CREATE INDEX IF NOT EXISTS vector_store_source_idx ON vector_store ((metadata->>'source'))",
                    "ANALYZE vector_store"
            );
        } else {
            log.warn("skip ANN index creation because embedding dimensions {} > 2000 (pgvector ANN limit)", embeddingDimensions);
            statements = List.of(
                    "DROP INDEX IF EXISTS vector_store_content_tsv_idx",
                    "ALTER TABLE vector_store DROP COLUMN IF EXISTS content_tsv",
                    "ALTER TABLE vector_store ADD COLUMN content_tsv tsvector GENERATED ALWAYS AS (to_tsvector('simple', coalesce(metadata->>'lexical_content', content, ''))) STORED",
                    "CREATE INDEX IF NOT EXISTS vector_store_content_tsv_idx ON vector_store USING GIN (content_tsv)",
                    "CREATE INDEX IF NOT EXISTS vector_store_status_idx ON vector_store ((metadata->>'status'))",
                    "CREATE INDEX IF NOT EXISTS vector_store_source_idx ON vector_store ((metadata->>'source'))",
                    "ANALYZE vector_store"
            );
        }
        for (String statement : statements) {
            jdbcTemplate.execute(statement);
        }
        log.info("vector indexes ensured for table vector_store");
    }
}
