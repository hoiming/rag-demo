package com.haiming.rag_demo.controller;



import com.haiming.rag_demo.api.ApiResponse;
import com.haiming.rag_demo.api.RagAnswerResponse;
import com.haiming.rag_demo.service.LlmResilienceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/rag")
public class RagController {

    private static final Logger log = LoggerFactory.getLogger(RagController.class);
    private static final int MAX_RETRY_TOP_K = 30;

    private final VectorStore vectorStore;
    private final LlmResilienceService llmResilienceService;

    public RagController(VectorStore vectorStore, LlmResilienceService llmResilienceService) {
        this.vectorStore = vectorStore;
        this.llmResilienceService = llmResilienceService;
    }

    @GetMapping("/ask")
    public ApiResponse<RagAnswerResponse> ask(@RequestParam String question,
                                              @RequestParam(defaultValue = "0.2") double threshold,
                                              @RequestParam(defaultValue = "20") int topK) {

        RetrievalResult firstPass = retrieveAndAnswer(question, threshold, topK);
        if (!firstPass.llmRequested) {
            return ApiResponse.of(new RagAnswerResponse("根据现有知识库无法回答该问题。"));
        }

        if (!looksTruncated(firstPass.answer)) {
            return ApiResponse.of(new RagAnswerResponse(firstPass.answer));
        }

        int retryTopK = Math.max(topK, MAX_RETRY_TOP_K);
        RetrievalResult retryPass = retrieveAndAnswer(question, threshold, retryTopK);
        log.info(
                "rag.ask retry question=\"{}\" retryTopK={} firstPassTruncated={} secondPassTruncated={}",
                question, retryTopK, true, looksTruncated(retryPass.answer)
        );
        return ApiResponse.of(new RagAnswerResponse(retryPass.answer));
    }

    private RetrievalResult retrieveAndAnswer(String question, double threshold, int topK) {
        SearchRequest request = SearchRequest.builder()
                .query(question)
                .topK(topK)
                .similarityThreshold(threshold)
                .filterExpression("status == 'active'")
                .build();

        List<Document> docs = vectorStore.similaritySearch(request);
        Object top1Mark = docs.isEmpty() ? null : extractTop1Mark(docs.get(0));
        boolean llmRequested = !docs.isEmpty();
        log.info(
                "rag.ask observed question=\"{}\" requestedChunks={} retrievedChunks={} top1Mark={} llmRequested={}",
                question, topK, docs.size(), top1Mark, llmRequested
        );
        if (!llmRequested) {
            return new RetrievalResult(false, "");
        }

        String context = docs.stream()
                .map(Document::getText)
                .collect(Collectors.joining("\n---\n"));
        String prompt = """
                你是一个严谨的助手。请仅根据以下上下文回答问题。
                如果上下文不包含答案，请直接说“根据现有资料无法回答”。
                不要编造信息。

                上下文：
                %s

                问题：%s
                """.formatted(context, question);
        try {
            String answer = llmResilienceService.callWithResilience(prompt);
            return new RetrievalResult(true, answer);
        } catch (LlmResilienceService.LlmTemporarilyUnavailableException ex) {
            log.warn("rag.ask llm unavailable question=\"{}\" reason={}", question, ex.getMessage());
            return new RetrievalResult(true, "当前模型服务繁忙，请稍后重试。");
        }
    }

    private boolean looksTruncated(String answer) {
        if (answer == null || answer.isBlank()) {
            return false;
        }
        return answer.contains("中断")
                || answer.contains("未完整")
                || answer.contains("无法完整")
                || answer.contains("此处截断")
                || answer.contains("后续内容");
    }

    private Object extractTop1Mark(Document doc) {
        if (doc == null) {
            return null;
        }
        Map<String, Object> metadata = doc.getMetadata();
        if (metadata.containsKey("distance")) {
            return metadata.get("distance");
        }
        if (metadata.containsKey("score")) {
            return metadata.get("score");
        }
        if (metadata.containsKey("similarity")) {
            return metadata.get("similarity");
        }
        return "N/A";
    }

    private record RetrievalResult(boolean llmRequested, String answer) {}
}