package com.haiming.rag_demo;


import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/doc")
public class DocumentController {

    private final VectorStore vectorStore;
    private final PDFIngestService pdfIngestService;
    public DocumentController(VectorStore vectorStore, PDFIngestService pdfIngestService) {
        this.vectorStore = vectorStore;
        this.pdfIngestService = pdfIngestService;
    }

    @PostMapping("/add")
    public String add(@RequestParam String content,
                      @RequestParam(defaultValue = "manual") String source,
                      @RequestParam(defaultValue = "1") int version) {
        Document doc = new Document(
                UUID.randomUUID().toString(),
                content,
                Map.of("source", source,
                        "version", version,
                        "status", "active")
        );
        vectorStore.add(List.of(doc));
        return "stored id=" + doc.getId();
    }

    @PostMapping("/upload")
    public String upload(@RequestParam("file") MultipartFile file,
                         @RequestParam(defaultValue = "book") String source,
                         @RequestParam(defaultValue = "1") int version) throws IOException {
        int count = pdfIngestService.ingest(file, source, version);
        return "已入库 " + count + " 个分块，source=" + source + ", version=" + version;
    }
}