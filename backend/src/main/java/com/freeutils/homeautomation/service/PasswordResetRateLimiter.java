package com.freeutils.homeautomation.service;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small in-memory rate limiter for password-reset endpoints.
 * This is best-effort per application instance (sufficient for single-node deployment)
 * and is intentionally conservative to reduce abuse.
 */
@Component
public class PasswordResetRateLimiter {

    private static final int MAX_FORGOT_PER_IP_PER_HOUR = 5;
    private static final int MAX_FORGOT_PER_EMAIL_PER_HOUR = 3;
    private static final int MAX_RESET_PER_IP_PER_HOUR = 20;
    private static final long WINDOW_MS = 60L * 60L * 1000L;

    private final Map<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public boolean allowForgotPassword(String ip, String normalizedEmail) {
        long now = Instant.now().toEpochMilli();
        boolean ipOk = allow("forgot:ip:" + safe(ip), MAX_FORGOT_PER_IP_PER_HOUR, now);
        boolean emailOk = allow("forgot:email:" + safe(normalizedEmail), MAX_FORGOT_PER_EMAIL_PER_HOUR, now);
        return ipOk && emailOk;
    }

    public boolean allowResetPassword(String ip) {
        long now = Instant.now().toEpochMilli();
        return allow("reset:ip:" + safe(ip), MAX_RESET_PER_IP_PER_HOUR, now);
    }

    private boolean allow(String key, int max, long now) {
        Deque<Long> deque = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            long cutoff = now - WINDOW_MS;
            while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
                deque.removeFirst();
            }
            if (deque.size() >= max) {
                return false;
            }
            deque.addLast(now);
            // Opportunistic cleanup to avoid unbounded growth.
            if (buckets.size() > 10000) {
                buckets.entrySet().removeIf(e -> {
                    Deque<Long> d = e.getValue();
                    synchronized (d) {
                        return d.isEmpty() || d.peekLast() < cutoff;
                    }
                });
            }
            return true;
        }
    }

    private String safe(String value) {
        if (value == null || value.isBlank()) return "unknown";
        return value.trim().toLowerCase();
    }
}
