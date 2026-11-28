package com.haiming.rag_demo.controller;

import com.haiming.rag_demo.api.ApiResponse;
import com.haiming.rag_demo.api.BatchExecutionProgressResponse;
import com.haiming.rag_demo.service.UploadBatchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/jobs")
public class JobProgressController {

    private final UploadBatchService uploadBatchService;

    public JobProgressController(UploadBatchService uploadBatchService) {
        this.uploadBatchService = uploadBatchService;
    }

    @GetMapping("/progress")
    public CompletableFuture<ApiResponse<BatchExecutionProgressResponse>> progress(@RequestParam long executionId) {
        return CompletableFuture.supplyAsync(() -> ApiResponse.of(uploadBatchService.progress(executionId)));
    }
}
