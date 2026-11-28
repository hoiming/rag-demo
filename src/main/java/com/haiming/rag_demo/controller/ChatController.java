package com.haiming.rag_demo.controller;

import com.haiming.rag_demo.api.ApiResponse;
import com.haiming.rag_demo.api.ChatResponse;
import com.haiming.rag_demo.service.LlmResilienceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatController {

    private final LlmResilienceService llmResilienceService;

    public ChatController(LlmResilienceService llmResilienceService) {
        this.llmResilienceService = llmResilienceService;
    }

    @GetMapping("/chat")
    public ApiResponse<ChatResponse> chat(@RequestParam String message) {
        try {
            return ApiResponse.of(new ChatResponse(llmResilienceService.callWithResilience(message)));
        } catch (LlmResilienceService.LlmTemporarilyUnavailableException ex) {
            return ApiResponse.of(new ChatResponse("当前模型服务繁忙，请稍后重试。"));
        }
    }
}
