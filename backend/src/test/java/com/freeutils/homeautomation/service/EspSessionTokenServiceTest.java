package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.EspSessionTokenResponse;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.EspSessionToken;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.EspSessionTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Tests for EspSessionTokenService covering token scope, expiration, device
 * binding, and unauthorized access prevention.
 */
class EspSessionTokenServiceTest {

    private EspSessionTokenRepository sessionTokenRepository;
    private DeviceRepository deviceRepository;
    private PasswordEncoder passwordEncoder;
    private EspSessionTokenService service;

    private Device device;

    @BeforeEach
    void setUp() {
        sessionTokenRepository = mock(EspSessionTokenRepository.class);
        deviceRepository = mock(DeviceRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        service = new EspSessionTokenService(sessionTokenRepository, deviceRepository, passwordEncoder);

        device = new Device();
        device.setId(1L);
        device.setUniqueId("ESP8266-ABCD1234");
        device.setDeviceKeyHash("$2a$10$hashed.device.key");
    }

    @Test
    void issueTokenWithValidDeviceKeyReturnsSessionToken() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("valid-device-key", "$2a$10$hashed.device.key")).thenReturn(true);
        when(sessionTokenRepository.findByToken(anyString())).thenReturn(Optional.empty());
        when(sessionTokenRepository.save(any(EspSessionToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        EspSessionTokenResponse response = service.issueToken("ESP8266-ABCD1234", false, "valid-device-key");

        assertNotNull(response.getToken());
        assertFalse(response.getToken().isBlank());
        assertEquals(600000L, response.getExpiresInMs()); // 10 minutes
        assertNull(response.getDeviceKey()); // device key auth does not return a new key
    }

    @Test
    void issueTokenWithInvalidDeviceKeyThrows() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("wrong-key", "$2a$10$hashed.device.key")).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> service.issueToken("ESP8266-ABCD1234", false, "wrong-key"));
    }

    @Test
    void issueTokenWithUnknownDeviceThrows() {
        when(deviceRepository.findByUniqueId("UNKNOWN")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> service.issueToken("UNKNOWN", false, "any-key"));
    }

    @Test
    void issueTokenWithBootstrapRotatesKeyAndReturnsNewKey() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.encode(anyString())).thenReturn("new-hashed-key");
        when(sessionTokenRepository.findByToken(anyString())).thenReturn(Optional.empty());
        when(sessionTokenRepository.save(any(EspSessionToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        EspSessionTokenResponse response = service.issueToken("ESP8266-ABCD1234", true, "bootstrap-secret");

        assertNotNull(response.getToken());
        assertNotNull(response.getDeviceKey()); // bootstrap auth returns a new device key
        assertFalse(response.getDeviceKey().isBlank());
        // Verify the device key hash was updated
        verify(deviceRepository).save(device);
        assertEquals("new-hashed-key", device.getDeviceKeyHash());
    }

    @Test
    void validateTokenValidTokenReturnsTrue() {
        EspSessionToken token = new EspSessionToken();
        token.setToken("valid-token");
        token.setDeviceId("ESP8266-ABCD1234");
        token.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));

        when(sessionTokenRepository.findByToken("valid-token")).thenReturn(Optional.of(token));

        assertTrue(service.validateToken("valid-token", "ESP8266-ABCD1234"));
    }

    @Test
    void validateTokenNonExistentTokenReturnsFalse() {
        when(sessionTokenRepository.findByToken("nonexistent")).thenReturn(Optional.empty());

        assertFalse(service.validateToken("nonexistent", "ESP8266-ABCD1234"));
    }

    @Test
    void validateTokenExpiredTokenReturnsFalse() {
        EspSessionToken token = new EspSessionToken();
        token.setToken("expired-token");
        token.setDeviceId("ESP8266-ABCD1234");
        token.setExpiresAt(Instant.now().minus(1, ChronoUnit.MINUTES));

        when(sessionTokenRepository.findByToken("expired-token")).thenReturn(Optional.of(token));

        assertFalse(service.validateToken("expired-token", "ESP8266-ABCD1234"));
    }

    @Test
    void validateTokenWrongDeviceIdReturnsFalse() {
        EspSessionToken token = new EspSessionToken();
        token.setToken("bound-token");
        token.setDeviceId("ESP8266-ABCD1234");
        token.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));

        when(sessionTokenRepository.findByToken("bound-token")).thenReturn(Optional.of(token));

        // Token bound to device ABCD1234 but validated against a different device
        assertFalse(service.validateToken("bound-token", "ESP8266-WXYZ9999"));
    }

    @Test
    void validateTokenNullDeviceIdOnlyChecksExistenceAndExpiry() {
        EspSessionToken token = new EspSessionToken();
        token.setToken("unbound-token");
        token.setDeviceId("ESP8266-ABCD1234");
        token.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));

        when(sessionTokenRepository.findByToken("unbound-token")).thenReturn(Optional.of(token));

        // With null deviceId, only existence and expiry are checked
        assertTrue(service.validateToken("unbound-token", null));
    }

    @Test
    void invalidateTokenRemovesToken() {
        EspSessionToken token = new EspSessionToken();
        token.setId(42L);
        token.setToken("to-invalidate");

        when(sessionTokenRepository.findByToken("to-invalidate")).thenReturn(Optional.of(token));

        service.invalidateToken("to-invalidate");

        verify(sessionTokenRepository).deleteById(42L);
    }

    @Test
    void invalidateTokenNonExistentTokenIsNoOp() {
        when(sessionTokenRepository.findByToken("missing")).thenReturn(Optional.empty());

        // Should not throw
        service.invalidateToken("missing");
    }

    @Test
    void issueTokenInvalidatesExistingTokensForSameDevice() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("valid-key", "$2a$10$hashed.device.key")).thenReturn(true);
        when(sessionTokenRepository.findByToken(anyString())).thenReturn(Optional.empty());
        when(sessionTokenRepository.save(any(EspSessionToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.issueToken("ESP8266-ABCD1234", false, "valid-key");

        // Existing tokens for this device should be deleted before issuing a new one
        verify(sessionTokenRepository).deleteByDeviceId("ESP8266-ABCD1234");
    }

    @Test
    void generatedTokenIsNotPredictable() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("key1", "$2a$10$hashed.device.key")).thenReturn(true);
        when(passwordEncoder.matches("key2", "$2a$10$hashed.device.key")).thenReturn(true);
        when(sessionTokenRepository.findByToken(anyString())).thenReturn(Optional.empty());
        when(sessionTokenRepository.save(any(EspSessionToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        EspSessionTokenResponse r1 = service.issueToken("ESP8266-ABCD1234", false, "key1");
        EspSessionTokenResponse r2 = service.issueToken("ESP8266-ABCD1234", false, "key2");

        assertNotEquals(r1.getToken(), r2.getToken());
    }
}
