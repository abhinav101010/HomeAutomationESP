package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ChangePasswordRequest;
import com.freeutils.homeautomation.dto.ForgotPasswordRequest;
import com.freeutils.homeautomation.dto.ResetPasswordRequest;
import com.freeutils.homeautomation.entity.PasswordResetToken;
import com.freeutils.homeautomation.entity.User;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.repository.PasswordResetTokenRepository;
import com.freeutils.homeautomation.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PasswordResetServiceTest {

    private UserRepository userRepository;
    private PasswordResetTokenRepository tokenRepository;
    private BCryptPasswordEncoder passwordEncoder;
    private PasswordResetMailService mailService;
    private PasswordResetRateLimiter rateLimiter;
    private PasswordResetService service;
    private User user;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        tokenRepository = mock(PasswordResetTokenRepository.class);
        passwordEncoder = new BCryptPasswordEncoder();
        mailService = mock(PasswordResetMailService.class);
        rateLimiter = mock(PasswordResetRateLimiter.class);
        when(rateLimiter.allowForgotPassword(anyString(), anyString())).thenReturn(true);
        when(rateLimiter.allowResetPassword(anyString())).thenReturn(true);
        service = new PasswordResetService(userRepository, tokenRepository, passwordEncoder, mailService, rateLimiter, 30);

        user = new User();
        user.setId(10L);
        user.setName("User");
        user.setPhone("9999999999");
        user.setEmail("user@example.com");
        user.setPassword(passwordEncoder.encode("OldPass123"));
        user.setTokenVersion(2L);
    }

    private HttpServletRequest req(String ip) {
        HttpServletRequest r = mock(HttpServletRequest.class);
        when(r.getRemoteAddr()).thenReturn(ip);
        return r;
    }

    @Test
    void forgotPasswordExistingUserCreatesHashedTokenAndSendsMail() {
        when(userRepository.findByEmailIgnoreCase("user@example.com")).thenReturn(Optional.of(user));
        when(tokenRepository.save(any(PasswordResetToken.class))).thenAnswer(i -> i.getArgument(0));

        ForgotPasswordRequest request = new ForgotPasswordRequest();
        request.setEmail("user@example.com");
        service.forgotPassword(request, req("1.2.3.4"));

        ArgumentCaptor<PasswordResetToken> tokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).invalidateAllActiveTokensForUser(eq(10L), any(Instant.class));
        verify(tokenRepository).save(tokenCaptor.capture());
        PasswordResetToken saved = tokenCaptor.getValue();
        assertNotNull(saved.getTokenHash());
        assertEquals(64, saved.getTokenHash().length());
        assertTrue(saved.getExpiresAt().isAfter(saved.getCreatedAt()));
        assertEquals(30 * 60, saved.getExpiresAt().getEpochSecond() - saved.getCreatedAt().getEpochSecond());

        ArgumentCaptor<String> rawTokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(mailService).sendPasswordResetEmail(eq("user@example.com"), rawTokenCaptor.capture());
        String rawToken = rawTokenCaptor.getValue();
        assertNotNull(rawToken);
        assertFalse(rawToken.isBlank());
        assertEquals(PasswordResetService.hashToken(rawToken), saved.getTokenHash());
        assertNotEquals(rawToken, saved.getTokenHash()); // raw token never stored
    }

    @Test
    void forgotPasswordUnknownEmailReturnsGenericNoMailNoToken() {
        when(userRepository.findByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());
        ForgotPasswordRequest request = new ForgotPasswordRequest();
        request.setEmail("missing@example.com");

        assertDoesNotThrow(() -> service.forgotPassword(request, req("1.2.3.4")));
        verify(mailService, never()).sendPasswordResetEmail(anyString(), anyString());
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void forgotPasswordRateLimitedIsGenericAndNoop() {
        when(rateLimiter.allowForgotPassword(anyString(), anyString())).thenReturn(false);
        ForgotPasswordRequest request = new ForgotPasswordRequest();
        request.setEmail("user@example.com");

        assertDoesNotThrow(() -> service.forgotPassword(request, req("1.2.3.4")));
        verifyNoInteractions(userRepository);
        verify(mailService, never()).sendPasswordResetEmail(anyString(), anyString());
    }

    @Test
    void resetPasswordValidTokenUpdatesPasswordBumpsVersionAndInvalidatesTokens() {
        String raw = PasswordResetService.generateRawToken();
        PasswordResetToken token = token(raw, Instant.now().plusSeconds(600), null);
        when(tokenRepository.findByTokenHashForUpdate(PasswordResetService.hashToken(raw))).thenReturn(Optional.of(token));
        when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(tokenRepository.save(any(PasswordResetToken.class))).thenAnswer(i -> i.getArgument(0));

        ResetPasswordRequest req = new ResetPasswordRequest();
        req.setToken(raw);
        req.setNewPassword("NewPass123");
        req.setConfirmPassword("NewPass123");
        service.resetPassword(req, req("1.2.3.4"));

        assertTrue(passwordEncoder.matches("NewPass123", user.getPassword()));
        assertFalse(passwordEncoder.matches("OldPass123", user.getPassword()));
        assertEquals(3L, user.getTokenVersion());
        assertNotNull(token.getUsedAt());
        verify(tokenRepository).invalidateActiveTokensForUser(eq(10L), eq(token.getId()), any(Instant.class));
    }

    @Test
    void resetPasswordInvalidTokenRejected() {
        when(tokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.empty());
        ResetPasswordRequest req = new ResetPasswordRequest();
        req.setToken("not-a-real-token");
        req.setNewPassword("NewPass123");
        req.setConfirmPassword("NewPass123");

        BadRequestException ex = assertThrows(BadRequestException.class, () -> service.resetPassword(req, req("1.2.3.4")));
        assertTrue(ex.getMessage().toLowerCase().contains("invalid") || ex.getMessage().toLowerCase().contains("expired"));
        verify(userRepository, never()).save(any());
    }

    @Test
    void resetPasswordExpiredTokenRejected() {
        String raw = PasswordResetService.generateRawToken();
        PasswordResetToken token = token(raw, Instant.now().minusSeconds(60), null);
        when(tokenRepository.findByTokenHashForUpdate(PasswordResetService.hashToken(raw))).thenReturn(Optional.of(token));

        ResetPasswordRequest req = new ResetPasswordRequest();
        req.setToken(raw);
        req.setNewPassword("NewPass123");
        req.setConfirmPassword("NewPass123");

        assertThrows(BadRequestException.class, () -> service.resetPassword(req, req("1.2.3.4")));
        verify(userRepository, never()).save(any());
    }

    @Test
    void resetPasswordUsedTokenRejected() {
        String raw = PasswordResetService.generateRawToken();
        PasswordResetToken token = token(raw, Instant.now().plusSeconds(600), Instant.now().minusSeconds(10));
        when(tokenRepository.findByTokenHashForUpdate(PasswordResetService.hashToken(raw))).thenReturn(Optional.of(token));

        ResetPasswordRequest req = new ResetPasswordRequest();
        req.setToken(raw);
        req.setNewPassword("NewPass123");
        req.setConfirmPassword("NewPass123");

        assertThrows(BadRequestException.class, () -> service.resetPassword(req, req("1.2.3.4")));
        verify(userRepository, never()).save(any());
    }

    @Test
    void resetPasswordRateLimitedRejectedGenerically() {
        when(rateLimiter.allowResetPassword(anyString())).thenReturn(false);
        ResetPasswordRequest req = new ResetPasswordRequest();
        req.setToken("anything");
        req.setNewPassword("NewPass123");
        req.setConfirmPassword("NewPass123");
        assertThrows(BadRequestException.class, () -> service.resetPassword(req, req("1.2.3.4")));
        verify(tokenRepository, never()).findByTokenHashForUpdate(anyString());
    }

    @Test
    void changePasswordWrongCurrentPasswordRejected() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        ChangePasswordRequest req = new ChangePasswordRequest();
        req.setCurrentPassword("wrong");
        req.setNewPassword("NewPass123");
        req.setConfirmPassword("NewPass123");

        assertThrows(BadRequestException.class, () -> service.changePassword(10L, req));
        verify(userRepository, never()).save(any());
        assertEquals(2L, user.getTokenVersion());
    }

    @Test
    void changePasswordRejectsSamePasswordAndMismatchedConfirm() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        ChangePasswordRequest same = new ChangePasswordRequest();
        same.setCurrentPassword("OldPass123");
        same.setNewPassword("OldPass123");
        same.setConfirmPassword("OldPass123");
        assertThrows(BadRequestException.class, () -> service.changePassword(10L, same));

        ChangePasswordRequest mismatch = new ChangePasswordRequest();
        mismatch.setCurrentPassword("OldPass123");
        mismatch.setNewPassword("NewPass123");
        mismatch.setConfirmPassword("NewPass124");
        assertThrows(BadRequestException.class, () -> service.changePassword(10L, mismatch));
    }

    @Test
    void changePasswordSuccessUpdatesHashBumpsVersionAndInvalidatesResets() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));

        ChangePasswordRequest req = new ChangePasswordRequest();
        req.setCurrentPassword("OldPass123");
        req.setNewPassword("NewPass123");
        req.setConfirmPassword("NewPass123");
        service.changePassword(10L, req);

        assertTrue(passwordEncoder.matches("NewPass123", user.getPassword()));
        assertEquals(3L, user.getTokenVersion());
        verify(tokenRepository).invalidateAllActiveTokensForUser(eq(10L), any(Instant.class));
    }

    @Test
    void concurrentResetAttemptsOnlyOneSucceeds() throws Exception {
        String raw = PasswordResetService.generateRawToken();
        PasswordResetToken token = token(raw, Instant.now().plusSeconds(600), null);
        // Simulate row-lock + committed-state visibility: only the first claimant sees unused.
        AtomicInteger claims = new AtomicInteger(0);
        when(tokenRepository.findByTokenHashForUpdate(PasswordResetService.hashToken(raw))).thenAnswer(inv -> {
            synchronized (token) {
                if (claims.get() == 0) {
                    claims.incrementAndGet();
                    PasswordResetToken fresh = token(raw, token.getExpiresAt(), null);
                    fresh.setId(token.getId());
                    fresh.setUser(user);
                    return Optional.of(fresh);
                }
                PasswordResetToken used = token(raw, token.getExpiresAt(), Instant.now());
                used.setId(token.getId());
                used.setUser(user);
                return Optional.of(used);
            }
        });
        when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(tokenRepository.save(any(PasswordResetToken.class))).thenAnswer(i -> i.getArgument(0));

        ResetPasswordRequest req = new ResetPasswordRequest();
        req.setToken(raw);
        req.setNewPassword("NewPass123");
        req.setConfirmPassword("NewPass123");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<Boolean> f1 = pool.submit(() -> attemptReset(req, ready, start));
        Future<Boolean> f2 = pool.submit(() -> attemptReset(req, ready, start));
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        boolean r1 = f1.get(5, TimeUnit.SECONDS);
        boolean r2 = f2.get(5, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertTrue(r1 ^ r2, "Exactly one concurrent reset attempt should succeed");
        assertEquals(3L, user.getTokenVersion(), "Password version should be bumped once");
    }

    private boolean attemptReset(ResetPasswordRequest req, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await(5, TimeUnit.SECONDS);
        try {
            service.resetPassword(req, req("1.2.3.4"));
            return true;
        } catch (BadRequestException e) {
            return false;
        }
    }

    private PasswordResetToken token(String raw, Instant expiresAt, Instant usedAt) {
        PasswordResetToken t = new PasswordResetToken();
        t.setId(99L);
        t.setUser(user);
        t.setTokenHash(PasswordResetService.hashToken(raw));
        t.setCreatedAt(Instant.now().minusSeconds(60));
        t.setExpiresAt(expiresAt);
        t.setUsedAt(usedAt);
        return t;
    }
}
