package com.haiming.rag_demo.controller;


import com.haiming.rag_demo.api.AddDocumentResponse;
import com.haiming.rag_demo.api.ApiResponse;
import com.haiming.rag_demo.api.BatchExecutionStatusResponse;
import com.haiming.rag_demo.api.UploadAcceptedResponse;
import com.haiming.rag_demo.service.ChineseTokenizerService;
import com.haiming.rag_demo.service.UploadBatchService;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/doc")
public class DocumentController {

    private final VectorStore vectorStore;
    private final ChineseTokenizerService chineseTokenizerService;
    private final UploadBatchService uploadBatchService;
    public DocumentController(
            VectorStore vectorStore,
            ChineseTokenizerService chineseTokenizerService,
            UploadBatchService uploadBatchService
    ) {
        this.vectorStore = vectorStore;
        this.chineseTokenizerService = chineseTokenizerService;
        this.uploadBatchService = uploadBatchService;
    }

    @PostMapping("/add")
    public ApiResponse<AddDocumentResponse> add(@RequestParam String content,
                                                @RequestParam(defaultValue = "manual") String source,
                                                @RequestParam(defaultValue = "1") int version) {
        Document doc = new Document(
                UUID.randomUUID().toString(),
                content,
                Map.of("source", source,
                        "version", version,
                        "status", "active",
                        "lexical_content", chineseTokenizerService.tokenize(content))
        );
        vectorStore.add(List.of(doc));
        return ApiResponse.of(new AddDocumentResponse(doc.getId()));
    }

    @PostMapping("/upload")
    public ApiResponse<UploadAcceptedResponse> upload(@RequestParam("file") MultipartFile file,
                                                      @RequestParam(defaultValue = "book") String source,
                                                      @RequestParam(defaultValue = "1") int version) throws Exception {
        Path tempFile = Files.createTempFile("rag-upload-", ".pdf");
        file.transferTo(tempFile);
        long executionId = uploadBatchService.launch(tempFile, source, version);
        return ApiResponse.of(new UploadAcceptedResponse(executionId, source, version, "批处理任务已提交"));
    }

    @GetMapping("/upload/status")
    public ApiResponse<BatchExecutionStatusResponse> uploadStatus(@RequestParam long executionId) {
        return ApiResponse.of(uploadBatchService.status(executionId));
    }
}