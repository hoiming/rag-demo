package com.haiming.rag_demo.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class ApiRateLimitFilter extends OncePerRequestFilter {

    private final int maxRequestsPerMinute;
    private final AtomicLong requestCounter = new AtomicLong(0);
    private final ConcurrentHashMap<String, FixedWindowCounter> counters = new ConcurrentHashMap<>();

    public ApiRateLimitFilter(@Value("${app.rate-limit.requests-per-minute:120}") int maxRequestsPerMinute) {
        this.maxRequestsPerMinute = maxRequestsPerMinute;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !(uri.startsWith("/rag")
                || uri.startsWith("/doc")
                || uri.startsWith("/jobs")
                || uri.startsWith("/chat")
                || uri.startsWith("/embed"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        long minuteSlot = System.currentTimeMillis() / 60_000L;
        String key = resolveClientAddress(request) + "|" + request.getRequestURI();
        FixedWindowCounter counter = counters.compute(key, (k, current) -> {
            if (current == null || current.minuteSlot != minuteSlot) {
                return new FixedWindowCounter(minuteSlot);
            }
            return current;
        });

        int current = counter.count.incrementAndGet();
        if (current > maxRequestsPerMinute) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"rate_limit_exceeded\",\"message\":\"Too many requests\"}");
            return;
        }

        if (requestCounter.incrementAndGet() % 500 == 0) {
            counters.entrySet().removeIf(entry -> entry.getValue().minuteSlot < minuteSlot - 1);
        }

        filterChain.doFilter(request, response);
    }

    private String resolveClientAddress(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor == null || forwardedFor.isBlank()) {
            return request.getRemoteAddr();
        }
        int splitIndex = forwardedFor.indexOf(',');
        return splitIndex > 0 ? forwardedFor.substring(0, splitIndex).trim() : forwardedFor.trim();
    }

    private static class FixedWindowCounter {
        private final long minuteSlot;
        private final AtomicInteger count;

        private FixedWindowCounter(long minuteSlot) {
            this.minuteSlot = minuteSlot;
            this.count = new AtomicInteger(0);
        }
    }
}
