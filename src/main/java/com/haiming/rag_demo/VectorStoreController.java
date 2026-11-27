package com.haiming.rag_demo;


import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/vector")
public class VectorStoreController {

    private final VectorStore vectorStore;

    public VectorStoreController(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    @PostMapping("/add")
    public String add(@RequestParam String content) {

        Document doc = new Document(content, Map.of("source", "manual-test"));
        vectorStore.add(List.of(doc));
        return "stored: " + content;
    }

    @GetMapping("/search")
    public List<String> search(@RequestParam String query) {


        List<Document> results = vectorStore.similaritySearch(
                org.springframework.ai.vectorstore.SearchRequest.builder()
                        .query(query)
                        .topK(3)
                        .build()
        );
        return results.stream().map(Document::getText).toList();
    }
}
