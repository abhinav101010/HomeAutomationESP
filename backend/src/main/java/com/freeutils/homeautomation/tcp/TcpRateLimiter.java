package com.freeutils.homeautomation.tcp;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Minimal in-memory rate limiter for connection/auth abuse protection (single-node).
 * Not a distributed limiter.
 */
public class TcpRateLimiter {
    private final int maxConnectionsPerIpPerMinute;
    private final int maxAuthFailuresPerIpPerMinute;
    private final ConcurrentMap<String, WindowCounter> connCounters = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, WindowCounter> authFailCounters = new ConcurrentHashMap<>();

    public TcpRateLimiter(int maxConnectionsPerIpPerMinute, int maxAuthFailuresPerIpPerMinute) {
        this.maxConnectionsPerIpPerMinute = maxConnectionsPerIpPerMinute;
        this.maxAuthFailuresPerIpPerMinute = maxAuthFailuresPerIpPerMinute;
    }

    public boolean allowConnection(String ip) {
        return allow(connCounters, ip, maxConnectionsPerIpPerMinute);
    }

    public boolean allowAuthFailure(String ip) {
        return allow(authFailCounters, ip, maxAuthFailuresPerIpPerMinute);
    }

    private boolean allow(ConcurrentMap<String, WindowCounter> map, String key, int limit) {
        if (key == null || key.isBlank()) key = "unknown";
        if (limit <= 0) return true;
        final String k = key;
        WindowCounter c = map.computeIfAbsent(k, x -> new WindowCounter());
        return c.tryAcquire(limit, 60_000L);
    }

    private static final class WindowCounter {
        private final AtomicLong windowStartMs = new AtomicLong(System.currentTimeMillis());
        private final AtomicInteger count = new AtomicInteger(0);

        synchronized boolean tryAcquire(int limit, long windowMs) {
            long now = System.currentTimeMillis();
            long start = windowStartMs.get();
            if (now - start >= windowMs) {
                windowStartMs.set(now);
                count.set(0);
            }
            int next = count.incrementAndGet();
            return next <= limit;
        }
    }
}
