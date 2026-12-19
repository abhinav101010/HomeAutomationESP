package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.EspSessionTokenResponse;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.EspSessionToken;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.EspSessionTokenRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Issues and validates short-lived session tokens for ESP8266 devices.
 *
 * Session tokens enable normal device communication (config polling, relay
 * state sync) over plain HTTP without transmitting permanent device keys or
 * the bootstrap secret.
 *
 * Tokens are issued over HTTPS after successful ESP header authentication and
 * are bound to a specific device ID with a short TTL.
 */
@Service
public class EspSessionTokenService {

    private static final int DEFAULT_TTL_MINUTES = 10;

    private final EspSessionTokenRepository sessionTokenRepository;
    private final DeviceRepository deviceRepository;
    private final PasswordEncoder passwordEncoder;

    public EspSessionTokenService(EspSessionTokenRepository sessionTokenRepository,
                                  DeviceRepository deviceRepository,
                                  PasswordEncoder passwordEncoder) {
        this.sessionTokenRepository = sessionTokenRepository;
        this.deviceRepository = deviceRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Issues a new session token for the given device.
     *
     * When authenticated via bootstrap key, also generates and returns a new
     * device key (rotating any previous one). When authenticated via device key,
     * deviceKey in the response is null.
     */
    @Transactional
    public EspSessionTokenResponse issueToken(String deviceId, boolean bootstrap, String providedKey) {
        Device device = deviceRepository.findByUniqueId(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not registered"));

        String rawKeyToReturn = null;

        if (bootstrap) {
            // Bootstrap rotates the key every time it is used.
            String newKey = generateSecureDeviceKey();
            device.setDeviceKeyHash(passwordEncoder.encode(newKey));
            deviceRepository.save(device);
            rawKeyToReturn = newKey;
        } else {
            // Validate the provided device key against the stored hash.
            String hash = device.getDeviceKeyHash();
            if (hash == null || hash.isBlank()
                    || !passwordEncoder.matches(providedKey, hash)) {
                throw new IllegalArgumentException("Invalid device key");
            }
        }

        // Invalidate any existing tokens for this device.
        sessionTokenRepository.deleteByDeviceId(deviceId);

        String token = generateSecureToken();
        Instant now = Instant.now();
        Instant expiresAt = now.plus(DEFAULT_TTL_MINUTES, ChronoUnit.MINUTES);

        EspSessionToken sessionToken = new EspSessionToken();
        sessionToken.setToken(token);
        sessionToken.setDeviceId(deviceId);
        sessionToken.setExpiresAt(expiresAt);
        sessionToken.setCreatedAt(now);
        sessionTokenRepository.save(sessionToken);

        long expiresInMs = TimeUnit.MINUTES.toMillis(DEFAULT_TTL_MINUTES);
        return new EspSessionTokenResponse(token, rawKeyToReturn, expiresInMs);
    }

    /**
     * Validates a session token.
     *
     * @param token    the session token value
     * @param deviceId optional device ID to bind-check; if null, only existence/expiry is checked
     * @return true if the token exists, has not expired, and (if deviceId given) matches the device
     */
    @Transactional(readOnly = true)
    public boolean validateToken(String token, String deviceId) {
        Optional<EspSessionToken> st = sessionTokenRepository.findByToken(token);
        if (st.isEmpty()) return false;
        EspSessionToken sessionToken = st.get();
        if (sessionToken.getExpiresAt().isBefore(Instant.now())) return false;
        if (deviceId != null && !sessionToken.getDeviceId().equals(deviceId)) return false;
        return true;
    }

    public void invalidateToken(String token) {
        sessionTokenRepository.deleteById(
                sessionTokenRepository.findByToken(token)
                        .map(EspSessionToken::getId)
                        .orElse(null));
    }

    private String generateSecureToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String generateSecureDeviceKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
