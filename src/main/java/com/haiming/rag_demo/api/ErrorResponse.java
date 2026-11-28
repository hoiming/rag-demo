package com.haiming.rag_demo.api;

public record ErrorResponse(
        String code,
        String message,
        String timestamp,
        String path
) {
}
