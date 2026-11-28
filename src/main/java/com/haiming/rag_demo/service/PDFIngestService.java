package com.haiming.rag_demo.service;

import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class PDFIngestService {

    private static final int CHUNK_SIZE = 800;
    private static final int OVERLAP = 150;
    private final ChineseTokenizerService chineseTokenizerService;

    public PDFIngestService(ChineseTokenizerService chineseTokenizerService) {
        this.chineseTokenizerService = chineseTokenizerService;
    }

    public List<Document> splitIntoChunks(String text, String source, int version) {
        List<Document> chunks = new ArrayList<>();
        // 先按空行/段落切
        String[] paragraphs = text.split("\\n\\s*\\n");
        int index = 0;
        for (String para : paragraphs) {
            String trimmed = para.trim();
            if (trimmed.isEmpty()) continue;
            // 段落本身超长，再按长度切
            if (trimmed.length() <= CHUNK_SIZE) {
                chunks.add(buildDoc(trimmed, source, version, index++));
            } else {
                for (int start = 0; start < trimmed.length(); start += CHUNK_SIZE - OVERLAP) {
                    int end = Math.min(start + CHUNK_SIZE, trimmed.length());
                    chunks.add(buildDoc(trimmed.substring(start, end).trim(), source, version, index++));
                    if (end == trimmed.length()) break;
                }
            }
        }
        return chunks;
    }

    private Document buildDoc(String text, String source, int version, int index) {
        String lexicalContent = chineseTokenizerService.tokenize(text);
        return Document.builder()
                .text(text)
                .metadata(Map.of(
                        "source", source,
                        "version", version,
                        "index", index,
                        "status", "active",
                        "lexical_content", lexicalContent
                ))
                .build();
    }
}