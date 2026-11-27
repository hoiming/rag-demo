package com.haiming.rag_demo;



import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PDFIngestService {

    private final VectorStore vectorStore;

    private static final int CHUNK_SIZE = 800;   // 每块约 800 字符
    private static final int OVERLAP = 150;      // 相邻块重叠 150 字符

    public PDFIngestService(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    public int ingest(MultipartFile file, String sourceName, int version) throws IOException {
        String fullText;
        try (InputStream is = file.getInputStream();
             PDDocument pdf = Loader.loadPDF(is.readAllBytes())) {
            PDFTextStripper stripper = new PDFTextStripper();
            fullText = stripper.getText(pdf);
        }

        List<Document> chunks = splitIntoChunks(fullText, sourceName, version);
        vectorStore.add(chunks);
        return chunks.size();
    }

    private List<Document> splitIntoChunks(String text, String source, int version) {
        List<Document> chunks = new ArrayList<>();
        int start = 0;
        int index = 0;
        while (start < text.length()) {
            int end = Math.min(start + CHUNK_SIZE, text.length());
            String chunk = text.substring(start, end).trim();
            if (!chunk.isEmpty()) {
                chunks.add(new Document(
                        UUID.randomUUID().toString(),
                        chunk,
                        Map.of("source", source,
                                "version", version,
                                "chunkIndex", index,
                                "status", "active")
                ));
                index++;
            }
            if (end == text.length()) break;
            start = end - OVERLAP;
        }
        return chunks;
    }
}