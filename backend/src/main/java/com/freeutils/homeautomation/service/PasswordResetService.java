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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final String GENERIC_FORGOT_RESPONSE = "If an account with that email exists, a password reset link has been sent.";
    private static final String GENERIC_RESET_ERROR = "This password reset link is invalid or has expired.";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetMailService mailService;
    private final PasswordResetRateLimiter rateLimiter;
    private final long expirationMinutes;

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetTokenRepository tokenRepository,
                                PasswordEncoder passwordEncoder,
                                PasswordResetMailService mailService,
                                PasswordResetRateLimiter rateLimiter,
                                @Value("${app.password-reset.expiration-minutes:30}") long expirationMinutes) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailService = mailService;
        this.rateLimiter = rateLimiter;
        this.expirationMinutes = expirationMinutes;
    }

    /**
     * Always returns a generic response to avoid account enumeration.
     * Rate limited by IP and normalized email.
     */
    @Transactional
    public void forgotPassword(ForgotPasswordRequest request, HttpServletRequest httpRequest) {
        String email = normalizeEmail(request.getEmail());
        String ip = clientIp(httpRequest);

        if (!rateLimiter.allowForgotPassword(ip, email)) {
            log.info("Password reset request rate-limited");
            return; // generic response at controller
        }

        Optional<User> userOpt = userRepository.findByEmailIgnoreCase(email);
        if (userOpt.isEmpty()) {
            // Do not reveal account existence.
            return;
        }

        User user = userOpt.get();
        Instant now = Instant.now();
        // Invalidate previous active reset tokens for this user before issuing a new one.
        tokenRepository.invalidateAllActiveTokensForUser(user.getId(), now);

        String rawToken = generateRawToken();
        PasswordResetToken entity = new PasswordResetToken();
        entity.setUser(user);
        entity.setTokenHash(hashToken(rawToken));
        entity.setCreatedAt(now);
        entity.setExpiresAt(now.plusSeconds(expirationMinutes * 60));
        entity.setRequestIp(truncate(ip, 45));
        tokenRepository.save(entity);

        // Send the email after the token is persisted. If delivery fails, we keep the response
        // generic and do not leak token or account details.
        try {
            mailService.sendPasswordResetEmail(user.getEmail(), rawToken);
        } catch (Exception e) {
            // Token remains valid for the configured window; do not expose token/link/credentials.
            log.warn("Password reset email delivery failed for a reset request: {}", e.getClass().getName());
        }
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request, HttpServletRequest httpRequest) {
        String ip = clientIp(httpRequest);
        if (!rateLimiter.allowResetPassword(ip)) {
            // Generic to avoid oracle/rate-limit probing details.
            throw new BadRequestException(GENERIC_RESET_ERROR);
        }
        if (request.getNewPassword() == null || !request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new BadRequestException("Passwords do not match");
        }

        String tokenHash = hashToken(request.getToken());
        Instant now = Instant.now();

        PasswordResetToken token = tokenRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new BadRequestException(GENERIC_RESET_ERROR));

        if (token.isUsed() || token.isExpired(now)) {
            throw new BadRequestException(GENERIC_RESET_ERROR);
        }

        User user = token.getUser();
        // Re-check to prevent reuse in concurrent requests (row is locked by tokenHash lookup).
        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            throw new BadRequestException("New password must be different from the current password");
        }

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        bumpTokenVersion(user);
        userRepository.save(user);

        token.setUsedAt(now);
        tokenRepository.save(token);
        // Invalidate any other outstanding reset tokens for this user.
        tokenRepository.invalidateActiveTokensForUser(user.getId(), token.getId(), now);

        // Best-effort cleanup of old records.
        tokenRepository.deleteExpiredOrUsedBefore(now.minusSeconds(7L * 24 * 60 * 60));
    }

    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest request) {
        if (request.getNewPassword() == null || !request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new BadRequestException("Passwords do not match");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw new BadRequestException("Current password is incorrect");
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            throw new BadRequestException("New password must be different from the current password");
        }

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        bumpTokenVersion(user);
        userRepository.save(user);
        // Invalidate outstanding reset tokens as a precaution.
        tokenRepository.invalidateAllActiveTokensForUser(user.getId(), Instant.now());
    }

    private void bumpTokenVersion(User user) {
        long current = user.getTokenVersion() == null ? 0L : user.getTokenVersion();
        user.setTokenVersion(current + 1);
    }

    static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }

    static String generateRawToken() {
        byte[] bytes = new byte[32]; // 256 bits
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hashToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BadRequestException(GENERIC_RESET_ERROR);
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hashed.length * 2);
            for (byte b : hashed) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    static String clientIp(HttpServletRequest request) {
        if (request == null) return "unknown";
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            // Use the left-most IP (original client) only as a rate-limit key.
            String first = forwarded.split(",")[0].trim();
            if (!first.isEmpty()) return first;
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) return realIp.trim();
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    public static String genericForgotResponse() {
        return GENERIC_FORGOT_RESPONSE;
    }
}
