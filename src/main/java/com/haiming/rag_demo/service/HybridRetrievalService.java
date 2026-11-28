package com.haiming.rag_demo.service;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class HybridRetrievalService {

    private final VectorStore vectorStore;
    private final JdbcTemplate jdbcTemplate;
    private final String mode;
    private final int bm25TopN;
    private final int vectorTopN;
    private final int rrfK;
    private final double bm25Weight;
    private final double vectorWeight;
    private final String tsConfig;
    private final ChineseTokenizerService chineseTokenizerService;

    public HybridRetrievalService(
            VectorStore vectorStore,
            JdbcTemplate jdbcTemplate,
            @Value("${app.retrieval.mode:hybrid}") String mode,
            @Value("${app.retrieval.bm25-top-n:30}") int bm25TopN,
            @Value("${app.retrieval.vector-top-n:30}") int vectorTopN,
            @Value("${app.retrieval.rrf-k:60}") int rrfK,
            @Value("${app.retrieval.bm25-weight:1.0}") double bm25Weight,
            @Value("${app.retrieval.vector-weight:1.0}") double vectorWeight,
            @Value("${app.retrieval.ts-config:simple}") String tsConfig,
            ChineseTokenizerService chineseTokenizerService
    ) {
        this.vectorStore = vectorStore;
        this.jdbcTemplate = jdbcTemplate;
        this.mode = mode == null ? "hybrid" : mode.trim().toLowerCase();
        this.bm25TopN = Math.max(1, bm25TopN);
        this.vectorTopN = Math.max(1, vectorTopN);
        this.rrfK = Math.max(1, rrfK);
        this.bm25Weight = bm25Weight;
        this.vectorWeight = vectorWeight;
        this.tsConfig = tsConfig == null || tsConfig.isBlank() ? "simple" : tsConfig;
        this.chineseTokenizerService = chineseTokenizerService;
    }

    public RetrievalBundle retrieve(String question, double threshold, int requestedTopK) {
        int finalTopK = Math.max(1, requestedTopK);
        List<Document> vectorDocs = retrieveVector(question, threshold, Math.max(vectorTopN, finalTopK));
        if ("vector".equals(mode)) {
            List<Document> docs = truncate(vectorDocs, finalTopK);
            return new RetrievalBundle(docs, vectorDocs.size(), 0, docs.size(), "vector");
        }

        List<Document> bm25Docs = retrieveBm25(question, Math.max(bm25TopN, finalTopK));
        List<Document> fused = fuseWithRrf(vectorDocs, bm25Docs, finalTopK);
        return new RetrievalBundle(fused, vectorDocs.size(), bm25Docs.size(), fused.size(), "hybrid");
    }

    private List<Document> retrieveVector(String question, double threshold, int topK) {
        SearchRequest request = SearchRequest.builder()
                .query(question)
                .topK(topK)
                .similarityThreshold(threshold)
                .filterExpression("status == 'active'")
                .build();
        return vectorStore.similaritySearch(request);
    }

    private List<Document> retrieveBm25(String question, int topN) {
        String lexicalQuery = chineseTokenizerService.tokenize(question);
        String sql = """
                SELECT id::text AS id, content
                FROM vector_store
                WHERE metadata->>'status' = 'active'
                  AND content_tsv @@ plainto_tsquery(CAST(? AS regconfig), CAST(? AS text))
                ORDER BY ts_rank_cd(content_tsv, plainto_tsquery(CAST(? AS regconfig), CAST(? AS text))) DESC
                LIMIT ?
                """;
        return jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new Document(
                        rs.getString("id"),
                        rs.getString("content"),
                        Map.of("source", "bm25", "status", "active")
                ),
                tsConfig, lexicalQuery, tsConfig, lexicalQuery, topN
        );
    }

    private List<Document> fuseWithRrf(List<Document> vectorDocs, List<Document> bm25Docs, int finalTopK) {
        Map<String, ScoredDoc> scored = new LinkedHashMap<>();
        accumulate(scored, vectorDocs, vectorWeight);
        accumulate(scored, bm25Docs, bm25Weight);
        return scored.values().stream()
                .sorted(Comparator.comparingDouble((ScoredDoc s) -> s.score).reversed())
                .limit(finalTopK)
                .map(s -> s.document)
                .toList();
    }

    private void accumulate(Map<String, ScoredDoc> scored, List<Document> docs, double weight) {
        for (int i = 0; i < docs.size(); i++) {
            Document doc = docs.get(i);
            String key = stableDocKey(doc);
            double contribution = weight / (rrfK + i + 1.0);
            scored.compute(key, (k, existing) -> {
                if (existing == null) {
                    return new ScoredDoc(doc, contribution);
                }
                existing.score += contribution;
                return existing;
            });
        }
    }

    private String stableDocKey(Document doc) {
        if (doc.getId() != null && !doc.getId().isBlank()) {
            return doc.getId();
        }
        String text = doc.getText() == null ? "" : doc.getText();
        return Integer.toHexString(text.hashCode());
    }

    private List<Document> truncate(List<Document> docs, int finalTopK) {
        if (docs.size() <= finalTopK) {
            return docs;
        }
        return new ArrayList<>(docs.subList(0, finalTopK));
    }

    public record RetrievalBundle(
            List<Document> documents,
            int vectorCandidates,
            int bm25Candidates,
            int fusedCandidates,
            String mode
    ) {
    }

    private static class ScoredDoc {
        private final Document document;
        private double score;

        private ScoredDoc(Document document, double score) {
            this.document = document;
            this.score = score;
        }
    }
}
