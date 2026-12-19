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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Tests for EspDeviceService covering session token auth, device-key validation,
 * bootstrap key rotation, and credential persistence.
 */
class EspDeviceServiceTest {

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
        device.setDeviceKeyHash("$2a$10$hashed.device.key");
        device.setFirmwareVersion("1.0.3");

        SecurityContextHolder.clearContext();
    }

    @Test
    void getConfigWithDeviceKeyAuthValidatesKeyHash() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("stored-key", "$2a$10$hashed.device.key")).thenReturn(true);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_DEVICE", "stored-key",
                        Collections.singletonList(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-ABCD1234");

        assertNotNull(result.getBody());
        assertTrue(result.getBody().isSuccess());
        assertEquals("ESP8266-ABCD1234", result.getBody().getData().getDeviceId());
        assertNull(result.getBody().getData().getDeviceKey()); // no new key for device auth
    }

    @Test
    void getConfigWithInvalidDeviceKeyThrows() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("wrong-key", "$2a$10$hashed.device.key")).thenReturn(false);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_DEVICE", "wrong-key",
                        Collections.singletonList(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        assertThrows(UnauthorizedEspException.class,
                () -> service.getConfig("ESP8266-ABCD1234"));
    }

    @Test
    void getConfigWithSessionAuthSkipsKeyValidationAndReturnsNoNewKey() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_SESSION", "session-token",
                        Collections.singletonList(new SimpleGrantedAuthority("ROLE_ESP_SESSION"))));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-ABCD1234");

        assertNotNull(result.getBody());
        assertTrue(result.getBody().isSuccess());
        assertEquals("ESP8266-ABCD1234", result.getBody().getData().getDeviceId());
        assertNull(result.getBody().getData().getDeviceKey()); // no new key for session auth
        // Verify no key hash validation was attempted (passwordEncoder.matches never called)
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void getConfigWithBootstrapAuthRotatesKeyAndReturnsNewKey() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.encode(anyString())).thenReturn("new-hashed-key");

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_BOOTSTRAP", "bootstrap-secret",
                        Collections.singletonList(new SimpleGrantedAuthority("ROLE_ESP_BOOTSTRAP"))));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-ABCD1234");

        assertNotNull(result.getBody());
        assertTrue(result.getBody().isSuccess());
        assertNotNull(result.getBody().getData().getDeviceKey()); // new key returned
        assertFalse(result.getBody().getData().getDeviceKey().isBlank());
        // Verify device was saved with new hash
        verify(deviceRepository).save(device);
        assertEquals("new-hashed-key", device.getDeviceKeyHash());
    }

    @Test
    void getConfigWithUnknownDeviceThrows() {
        when(deviceRepository.findByUniqueId("UNKNOWN")).thenReturn(Optional.empty());

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_DEVICE", "key",
                        Collections.singletonList(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        assertThrows(com.freeutils.homeautomation.exception.ResourceNotFoundException.class,
                () -> service.getConfig("UNKNOWN"));
    }

    @Test
    void getConfigWithMissingCredentialsThrows() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-unknown", null,
                        Collections.emptyList()));

        assertThrows(UnauthorizedEspException.class,
                () -> service.getConfig("ESP8266-ABCD1234"));
    }

    @Test
    void getConfigReturnsConfigFields() {
        when(deviceRepository.findByUniqueId("ESP8266-ABCD1234")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("stored-key", "$2a$10$hashed.device.key")).thenReturn(true);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_DEVICE", "stored-key",
                        Collections.singletonList(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-ABCD1234");

        EspConfigResponse config = result.getBody().getData();
        assertEquals("ESP8266-ABCD1234", config.getDeviceId());
        assertEquals("my-wifi", config.getSsid());
        assertEquals("wifi-pass", config.getPassword());
        assertEquals("0000", config.getD_status());
        assertEquals("1.0.3", config.getFirmwareVersion());
    }
}
