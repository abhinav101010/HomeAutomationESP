package com.freeutils.homeautomation.service;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Best-effort per-instance in-memory rate limiter for authentication and account
 * deletion attempts (password guessing / repeated deletion protection).
 *
 * <p>Keys are never logged. For multi-instance deployments, also enforce limits
 * at the reverse proxy / edge layer.
 */
@Component
public class AuthRateLimiter {

    // Per-IP caps are intentionally conservative because a reverse proxy may forward
    // all requests from a single remote address. The per-identifier/per-user caps provide
    // the primary password-guessing and repeated-deletion protection.
    private static final int MAX_LOGIN_PER_IP_PER_15M = 200;
    private static final int MAX_LOGIN_PER_IDENTIFIER_PER_15M = 10;
    private static final int MAX_DELETE_PER_IP_PER_HOUR = 60;
    private static final int MAX_DELETE_PER_USER_PER_HOUR = 5;

    private static final long LOGIN_WINDOW_MS = 15L * 60L * 1000L;
    private static final long DELETE_WINDOW_MS = 60L * 60L * 1000L;

    private final Map<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public boolean allowLogin(String ip, String identifier) {
        long now = Instant.now().toEpochMilli();
        boolean ipOk = allow("login:ip:" + safe(ip), MAX_LOGIN_PER_IP_PER_15M, LOGIN_WINDOW_MS, now);
        boolean identifierOk = allow("login:id:" + safe(identifier),
                MAX_LOGIN_PER_IDENTIFIER_PER_15M, LOGIN_WINDOW_MS, now);
        return ipOk && identifierOk;
    }

    public boolean allowAccountDeletion(String ip, Long userId) {
        long now = Instant.now().toEpochMilli();
        boolean ipOk = allow("delete:ip:" + safe(ip), MAX_DELETE_PER_IP_PER_HOUR, DELETE_WINDOW_MS, now);
        boolean userOk = allow("delete:user:" + (userId == null ? "unknown" : userId),
                MAX_DELETE_PER_USER_PER_HOUR, DELETE_WINDOW_MS, now);
        return ipOk && userOk;
    }

    private boolean allow(String key, int max, long windowMs, long now) {
        Deque<Long> deque = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            long cutoff = now - windowMs;
            while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
                deque.removeFirst();
            }
            if (deque.size() >= max) {
                return false;
            }
            deque.addLast(now);
            if (buckets.size() > 10000) {
                buckets.entrySet().removeIf(e -> {
                    Deque<Long> d = e.getValue();
                    synchronized (d) {
                        return d.isEmpty() || d.peekLast() < now - DELETE_WINDOW_MS;
                    }
                });
            }
            return true;
        }
    }

    private String safe(String value) {
        if (value == null || value.isBlank()) return "unknown";
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
