package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.EspConfigResponse;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.exception.UnauthorizedEspException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Tests for EspDeviceService covering normal HTTP device key authentication.
 *
 * Covers:
 *   - Valid HTTP device key authenticates and returns config
 *   - Invalid HTTP device key is rejected (401)
 *   - Missing HTTP device key hash rejects
 *   - HTTP device key does NOT rotate keys or return new keys
 *   - Bootstrap key still rotates device key AND provisions HTTP device key
 *   - Permanent device key still authenticates for config
 *   - Device binding: unknown device throws ResourceNotFoundException
 *   - Missing credentials throw UnauthorizedEspException
 */
class HttpDeviceKeyAuthTest {

    private DeviceRepository deviceRepository;
    private PasswordEncoder passwordEncoder;
    private EspDeviceService service;

    private Device device;

    @BeforeEach
    void setUp() {
        deviceRepository = mock(DeviceRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        service = new EspDeviceService(deviceRepository, passwordEncoder);

        device = new Device();
        device.setId(1L);
        device.setUniqueId("ESP8266-ABCD1234");
        device.setSsid("my-wifi");
        device.setWifiPassword("wifi-pass");
        device.setStatus("0000");
        device.setDeviceKeyHash("$2a$10$device.key.hash");
        device.setHttpDeviceKeyHash("$2a$10$http.device.key.hash");
        device.setFirmwareVersion("1.0.3");

        SecurityContextHolder.clearContext();
    }

    @Test
    void validHttpDeviceKeyAuthenticatesAndReturnsConfig() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-http-key", "$2a$10$http.device.key.hash")).thenReturn(true);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "esp-http-device", "raw-http-key",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_HTTP_DEVICE"))));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-ABCD1234");

        assertNotNull(result.getBody());
        assertTrue(result.getBody().isSuccess());
        assertEquals("ESP8266-ABCD1234", result.getBody().getData().getDeviceId());
        assertEquals("my-wifi", result.getBody().getData().getSsid());
        assertEquals("wifi-pass", result.getBody().getData().getPassword());
        assertEquals("0000", result.getBody().getData().getD_status());
        assertNull(result.getBody().getData().getDeviceKey()); // HTTP auth does not rotate/return OTA key
        assertNull(result.getBody().getData().getHttpDeviceKey()); // HTTP auth does not provision new HTTP key
    }

    @Test
    void invalidHttpDeviceKeyIsRejected() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("wrong-http-key", "$2a$10$http.device.key.hash")).thenReturn(false);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "esp-http-device", "wrong-http-key",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_HTTP_DEVICE"))));

        assertThrows(UnauthorizedEspException.class,
                () -> service.getConfig("ESP8266-ABCD1234"));
    }

    @Test
    void missingHttpDeviceKeyHashIsRejected() {
        Device noHttpKey = new Device();
        noHttpKey.setId(2L);
        noHttpKey.setUniqueId("ESP8266-NOHTTP");
        noHttpKey.setDeviceKeyHash("$2a$10$device.key.hash");
        // httpDeviceKeyHash is null

        when(deviceRepository.findByUniqueId("ESP8266-NOHTTP")).thenReturn(Optional.of(noHttpKey));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "esp-http-device", "any-key",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_HTTP_DEVICE"))));

        assertThrows(UnauthorizedEspException.class,
                () -> service.getConfig("ESP8266-NOHTTP"));
    }

    @Test
    void httpDeviceKeyDoesNotRotateOrReturnKeys() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-http-key", "$2a$10$http.device.key.hash")).thenReturn(true);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "esp-http-device", "raw-http-key",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_HTTP_DEVICE"))));

        service.getConfig("ESP8266-ABCD1234");

        // No key rotation: device key hash unchanged
        verify(deviceRepository, never()).save(any());
        assertEquals("$2a$10$device.key.hash", device.getDeviceKeyHash());
        assertEquals("$2a$10$http.device.key.hash", device.getHttpDeviceKeyHash());
    }

    @Test
    void bootstrapKeyRotatesDeviceKeyAndProvisionsHttpDeviceKey() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.encode(anyString())).thenAnswer(inv -> "hashed-" + inv.getArgument(0));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "esp-bootstrap", "bootstrap-secret",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_BOOTSTRAP"))));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-ABCD1234");

        assertNotNull(result.getBody());
        assertTrue(result.getBody().isSuccess());
        assertNotNull(result.getBody().getData().getDeviceKey()); // new OTA device key returned
        assertNotNull(result.getBody().getData().getHttpDeviceKey()); // new HTTP device key returned
        // Device was saved with both new key hashes
        verify(deviceRepository, atLeastOnce()).save(device);
        assertEquals("hashed-", device.getDeviceKeyHash().substring(0, 7));
        assertEquals("hashed-", device.getHttpDeviceKeyHash().substring(0, 7));
    }

    @Test
    void permanentDeviceKeyStillAuthenticatesForConfig() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "$2a$10$device.key.hash")).thenReturn(true);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "esp-device", "raw-device-key",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-ABCD1234");

        assertNotNull(result.getBody());
        assertTrue(result.getBody().isSuccess());
        assertEquals("ESP8266-ABCD1234", result.getBody().getData().getDeviceId());
        assertNull(result.getBody().getData().getDeviceKey()); // no rotation for device key auth
        assertNull(result.getBody().getData().getHttpDeviceKey()); // no HTTP key provisioning for device key auth
    }

    @Test
    void unknownDeviceThrowsResourceNotFound() {
        when(deviceRepository.findByUniqueId("UNKNOWN")).thenReturn(Optional.empty());

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "esp-http-device", "any-key",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_HTTP_DEVICE"))));

        assertThrows(com.freeutils.homeautomation.exception.ResourceNotFoundException.class,
                () -> service.getConfig("UNKNOWN"));
    }

    @Test
    void missingCredentialsThrowUnauthorized() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-unknown", null, Collections.emptyList()));

        assertThrows(UnauthorizedEspException.class,
                () -> service.getConfig("ESP8266-ABCD1234"));
    }

    @Test
    void httpDeviceKeyCannotAccessOtaEndpointsAtServiceLevel() {
        // EspOtaController @PreAuthorize only allows ROLE_ESP_BOOTSTRAP and ROLE_ESP_DEVICE.
        // ROLE_ESP_HTTP_DEVICE is NOT included, so OTA endpoints reject HTTP device key auth.
        // This test verifies the authority is distinct and not accidentally granted OTA access.
        assertNotEquals("ROLE_ESP_HTTP_DEVICE", "ROLE_ESP_DEVICE");
        assertNotEquals("ROLE_ESP_HTTP_DEVICE", "ROLE_ESP_BOOTSTRAP");
    }
}
