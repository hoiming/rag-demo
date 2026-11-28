package com.haiming.rag_demo;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class RetrievalEvaluationTest {

    @Autowired
    private VectorStore vectorStore;

    @Test
    void evaluateRetrieval() throws Exception {
        double minAnswerableHitRate = Double.parseDouble(
                System.getProperty("rag.eval.minAnswerableHitRate", "0.80")
        );
        double minUnanswerablePassRate = Double.parseDouble(
                System.getProperty("rag.eval.minUnanswerablePassRate", "0.00")
        );

        ObjectMapper mapper = new ObjectMapper();
        InputStream is = getClass().getClassLoader().getResourceAsStream("golden-dataset.json");
        assertNotNull(is, "golden-dataset.json is required");
        List<Map<String, Object>> dataset = mapper.readValue(is, new TypeReference<>() {});

        int answerableTotal = 0, answerableHit = 0;
        int unanswerableTotal = 0, unanswerablePass = 0;

        for (Map<String, Object> item : dataset) {
            String question = (String) item.get("question");
            String type = (String) item.get("type");
            List<String> keywords = (List<String>) item.get("expected_keywords");

            List<Document> docs = vectorStore.similaritySearch(
                    SearchRequest.builder()
                            .query(question)
                            .topK(5)
                            .build()
            );

            if ("answerable".equals(type)) {
                answerableTotal++;
                boolean hit = docs.stream().anyMatch(doc ->
                        keywords.stream().anyMatch(k -> doc.getText().contains(k)));
                if (hit) answerableHit++;
                System.out.printf("[%s] %s -> 召回 %d 条, 命中=%s%n",
                        item.get("id"), question, docs.size(), hit);
            } else {
                unanswerableTotal++;
                boolean pass = docs.isEmpty();
                if (pass) unanswerablePass++;
                System.out.printf("[%s] %s -> 召回 %d 条, 兜底=%s%n",
                        item.get("id"), question, docs.size(), pass);
            }
        }

        System.out.printf("%n=== 检索评估结果 ===%n");
        System.out.printf("有答案问题命中率: %d/%d%n", answerableHit, answerableTotal);
        System.out.printf("无答案问题兜底率: %d/%d%n", unanswerablePass, unanswerableTotal);

        double answerableHitRate = answerableTotal == 0 ? 1.0 : (double) answerableHit / answerableTotal;
        double unanswerablePassRate = unanswerableTotal == 0 ? 1.0 : (double) unanswerablePass / unanswerableTotal;

        assertTrue(
                answerableHitRate >= minAnswerableHitRate,
                "Answerable hit-rate gate failed: actual=%.3f, expected>=%.3f".formatted(answerableHitRate, minAnswerableHitRate)
        );
        assertTrue(
                unanswerablePassRate >= minUnanswerablePassRate,
                "Unanswerable fallback-rate gate failed: actual=%.3f, expected>=%.3f".formatted(unanswerablePassRate, minUnanswerablePassRate)
        );
    }
}