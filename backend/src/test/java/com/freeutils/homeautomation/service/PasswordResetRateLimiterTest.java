package com.freeutils.homeautomation.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordResetRateLimiterTest {

    @Test
    void forgotPasswordRateLimitBlocksAfterThreshold() {
        PasswordResetRateLimiter limiter = new PasswordResetRateLimiter();
        for (int i = 0; i < 3; i++) {
            assertTrue(limiter.allowForgotPassword("1.2.3.4", "user@example.com"));
        }
        assertFalse(limiter.allowForgotPassword("1.2.3.4", "user@example.com"));
    }

    @Test
    void resetRateLimitBlocksAfterThreshold() {
        PasswordResetRateLimiter limiter = new PasswordResetRateLimiter();
        for (int i = 0; i < 20; i++) {
            assertTrue(limiter.allowResetPassword("1.2.3.4"));
        }
        assertFalse(limiter.allowResetPassword("1.2.3.4"));
    }
}
