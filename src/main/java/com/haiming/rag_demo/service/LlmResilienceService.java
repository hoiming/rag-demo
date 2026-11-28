package com.haiming.rag_demo.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class LlmResilienceService {

    private static final Logger log = LoggerFactory.getLogger(LlmResilienceService.class);

    private final ChatClient chatClient;
    private final long timeoutMs;
    private final int maxAttempts;
    private final long initialBackoffMs;
    private final int circuitFailureThreshold;
    private final long circuitOpenMs;

    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicLong circuitOpenedUntilEpochMs = new AtomicLong(0L);

    public LlmResilienceService(
            @Qualifier("chatClientBuilder") ChatClient.Builder builder,
            @Value("${app.llm.timeout-ms:12000}") long timeoutMs,
            @Value("${app.llm.retry.max-attempts:2}") int maxAttempts,
            @Value("${app.llm.retry.initial-backoff-ms:300}") long initialBackoffMs,
            @Value("${app.llm.circuit.failure-threshold:4}") int circuitFailureThreshold,
            @Value("${app.llm.circuit.open-ms:20000}") long circuitOpenMs
    ) {
        this.chatClient = builder.build();
        this.timeoutMs = timeoutMs;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.initialBackoffMs = Math.max(0, initialBackoffMs);
        this.circuitFailureThreshold = Math.max(1, circuitFailureThreshold);
        this.circuitOpenMs = Math.max(1000, circuitOpenMs);
    }

    public String callWithResilience(String prompt) {
        long now = System.currentTimeMillis();
        long openedUntil = circuitOpenedUntilEpochMs.get();
        if (openedUntil > now) {
            throw new LlmTemporarilyUnavailableException("LLM circuit is open");
        }

        Throwable lastFailure = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String result = CompletableFuture.supplyAsync(() ->
                                chatClient.prompt().user(prompt).call().content())
                        .orTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                        .join();
                consecutiveFailures.set(0);
                circuitOpenedUntilEpochMs.set(0L);
                return result;
            } catch (CompletionException ex) {
                Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                lastFailure = cause;
                onFailure(cause, attempt);
                sleepBackoff(attempt);
            } catch (RuntimeException ex) {
                lastFailure = ex;
                onFailure(ex, attempt);
                sleepBackoff(attempt);
            }
        }

        throw new LlmTemporarilyUnavailableException("LLM call failed after retries", lastFailure);
    }

    private void onFailure(Throwable failure, int attempt) {
        int failures = consecutiveFailures.incrementAndGet();
        if (failures >= circuitFailureThreshold) {
            long openUntil = System.currentTimeMillis() + circuitOpenMs;
            circuitOpenedUntilEpochMs.set(openUntil);
            consecutiveFailures.set(0);
            log.warn("llm circuit opened attempt={} reason={} openMs={}",
                    attempt, shortReason(failure), circuitOpenMs);
        } else {
            log.warn("llm call failed attempt={} reason={} remainingBeforeOpen={}",
                    attempt, shortReason(failure), circuitFailureThreshold - failures);
        }
    }

    private void sleepBackoff(int attempt) {
        if (attempt >= maxAttempts) {
            return;
        }
        long sleepMs = initialBackoffMs * attempt;
        if (sleepMs <= 0) {
            return;
        }
        try {
            Thread.sleep(sleepMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmTemporarilyUnavailableException("LLM retry interrupted", e);
        }
    }

    private String shortReason(Throwable failure) {
        if (failure instanceof TimeoutException) {
            return "timeout";
        }
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        return failure.getClass().getSimpleName() + ": " + message;
    }

    public static class LlmTemporarilyUnavailableException extends RuntimeException {
        public LlmTemporarilyUnavailableException(String message) {
            super(message);
        }

        public LlmTemporarilyUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
