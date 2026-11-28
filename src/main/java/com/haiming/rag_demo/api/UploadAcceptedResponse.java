package com.haiming.rag_demo.api;

public record UploadAcceptedResponse(
        long executionId,
        String source,
        int version,
        String message
) {
}
