package com.freeutils.homeautomation.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthRateLimiterTest {

    @Test
    void loginLimitsPerIdentifierAndPerIp() {
        AuthRateLimiter limiter = new AuthRateLimiter();
        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.allowLogin("10.0.0.1", "user@example.com"));
        }
        // Identifier cap reached even from a different IP.
        assertFalse(limiter.allowLogin("10.0.0.2", "USER@EXAMPLE.COM"));
        // Other identifiers remain allowed from a different IP.
        assertTrue(limiter.allowLogin("10.0.0.2", "other@example.com"));
    }

    @Test
    void accountDeletionLimitsPerUserAndPerIp() {
        AuthRateLimiter limiter = new AuthRateLimiter();
        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.allowAccountDeletion("10.0.0.1", 42L));
        }
        // User cap reached even from a different IP.
        assertFalse(limiter.allowAccountDeletion("10.0.0.2", 42L));
        // A different user from a different IP is still allowed.
        assertTrue(limiter.allowAccountDeletion("10.0.0.2", 43L));
    }
}
