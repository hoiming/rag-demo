package com.haiming.rag_demo;


import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/doc")
public class DocumentController {

    private final VectorStore vectorStore;
    private final UploadBatchService uploadBatchService;
    public DocumentController(VectorStore vectorStore, UploadBatchService uploadBatchService) {
        this.vectorStore = vectorStore;
        this.uploadBatchService = uploadBatchService;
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
                         @RequestParam(defaultValue = "1") int version) throws Exception {
        Path tempFile = Files.createTempFile("rag-upload-", ".pdf");
        file.transferTo(tempFile);
        long executionId = uploadBatchService.launch(tempFile, source, version);
        return "批处理任务已提交，executionId=" + executionId + ", source=" + source + ", version=" + version;
    }

    @GetMapping("/upload/status")
    public Map<String, Object> uploadStatus(@RequestParam long executionId) {
        try {
            return uploadBatchService.status(executionId);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }
}