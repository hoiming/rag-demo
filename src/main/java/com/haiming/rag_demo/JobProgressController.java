package com.haiming.rag_demo;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/jobs")
public class JobProgressController {

    private final UploadBatchService uploadBatchService;

    public JobProgressController(UploadBatchService uploadBatchService) {
        this.uploadBatchService = uploadBatchService;
    }

    @GetMapping("/progress")
    public CompletableFuture<Map<String, Object>> progress(@RequestParam long executionId) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return uploadBatchService.progress(executionId);
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
            }
        });
    }
}
