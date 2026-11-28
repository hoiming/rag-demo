package com.haiming.rag_demo.api;

public record BatchExecutionStatusResponse(
        long executionId,
        String jobName,
        String status,
        String exitCode,
        String submittedAt,
        String startedAt,
        String endedAt,
        Integer ingestedChunks
) {
}
