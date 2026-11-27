package com.haiming.rag_demo;



import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/rag")
public class RagController {

    private final VectorStore vectorStore;
    private final ChatClient chatClient;

    public RagController(VectorStore vectorStore, ChatClient.Builder builder) {
        this.vectorStore = vectorStore;
        this.chatClient = builder.build();
    }

    @GetMapping("/ask")
    public String ask(@RequestParam String question,
                      @RequestParam(defaultValue = "0.7") double threshold,
                      @RequestParam(defaultValue = "3") int topK) {

        // 1. 检索：带 topK 和相似度阈值
        SearchRequest request = SearchRequest.builder()
                .query(question)
                .topK(topK)
                .similarityThreshold(threshold)
                .filterExpression("status == 'active'")  // 过滤失效文档
                .build();

        List<Document> docs = vectorStore.similaritySearch(request);

        // 2. 阈值兜底：如果检索结果为空，直接返回“无法回答”
        if (docs.isEmpty()) {
            return "根据现有知识库无法回答该问题。";
        }

        // 3. 组装上下文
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

        // 4. 调用 DeepSeek 生成
        return chatClient.prompt().user(prompt).call().content();
    }
}