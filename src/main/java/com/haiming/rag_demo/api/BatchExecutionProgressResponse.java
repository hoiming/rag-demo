package com.haiming.rag_demo.api;

public record BatchExecutionProgressResponse(
        long executionId,
        String jobName,
        String status,
        int progressPercent,
        int processedPages,
        int totalPages,
        int ingestedChunks,
        String submittedAt,
        String startedAt,
        String endedAt
) {
}
