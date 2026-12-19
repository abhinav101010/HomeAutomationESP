package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.EspConfigResponse;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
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
import static org.mockito.Mockito.*;

/**
 * Focused tests for the HTTP config polling architecture requirements:
 * - permanent ESP device key (X-ESP-Device-Key / ROLE_ESP_DEVICE) can fetch config
 * - missing/invalid key is rejected
 * - device cannot fetch another device's config
 * - no key rotation / no secret leakage on normal polling
 */
class EspConfigHttpAuthTest {

    private DeviceRepository deviceRepository;
    private PasswordEncoder passwordEncoder;
    private EspDeviceService service;

    private Device deviceA;
    private Device deviceB;

    @BeforeEach
    void setUp() {
        deviceRepository = mock(DeviceRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        service = new EspDeviceService(deviceRepository, passwordEncoder);

        deviceA = new Device();
        deviceA.setId(1L);
        deviceA.setUniqueId("ESP8266-AAAABBBB");
        deviceA.setSsid("wifi-a");
        deviceA.setWifiPassword("pass-a");
        deviceA.setStatus("1010");
        deviceA.setDeviceKeyHash("$2a$hashA");
        deviceA.setFirmwareVersion("1.0.0");

        deviceB = new Device();
        deviceB.setId(2L);
        deviceB.setUniqueId("ESP8266-CCCCDDDD");
        deviceB.setSsid("wifi-b");
        deviceB.setWifiPassword("pass-b");
        deviceB.setStatus("0101");
        deviceB.setDeviceKeyHash("$2a$hashB");
        deviceB.setFirmwareVersion("1.0.0");

        SecurityContextHolder.clearContext();
    }

    @Test
    void validPermanentDeviceKeyReturnsConfigForThatDevice() {
        when(deviceRepository.findByUniqueId("ESP8266-AAAABBBB")).thenReturn(Optional.of(deviceA));
        when(passwordEncoder.matches("raw-key-a", "$2a$hashA")).thenReturn(true);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_DEVICE", "raw-key-a",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-AAAABBBB");

        assertNotNull(result.getBody());
        assertTrue(result.getBody().isSuccess());
        EspConfigResponse data = result.getBody().getData();
        assertEquals("ESP8266-AAAABBBB", data.getDeviceId());
        assertEquals("wifi-a", data.getSsid());
        assertEquals("pass-a", data.getPassword());
        assertEquals("1010", data.getD_status());
        assertNull(data.getDeviceKey(), "permanent-key polling must not rotate/return device key");
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void invalidPermanentDeviceKeyIsRejected() {
        when(deviceRepository.findByUniqueId("ESP8266-AAAABBBB")).thenReturn(Optional.of(deviceA));
        when(passwordEncoder.matches("wrong-key", "$2a$hashA")).thenReturn(false);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_DEVICE", "wrong-key",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        assertThrows(UnauthorizedEspException.class, () -> service.getConfig("ESP8266-AAAABBBB"));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void missingKeyIsRejected() {
        when(deviceRepository.findByUniqueId("ESP8266-AAAABBBB")).thenReturn(Optional.of(deviceA));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-unknown", null, Collections.emptyList()));

        assertThrows(UnauthorizedEspException.class, () -> service.getConfig("ESP8266-AAAABBBB"));
    }

    @Test
    void deviceACannotAccessDeviceBConfigWithDeviceAKey() {
        // Request targets device B, but credential is device A's raw key.
        when(deviceRepository.findByUniqueId("ESP8266-CCCCDDDD")).thenReturn(Optional.of(deviceB));
        when(passwordEncoder.matches("raw-key-a", "$2a$hashB")).thenReturn(false);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_DEVICE", "raw-key-a",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        assertThrows(UnauthorizedEspException.class, () -> service.getConfig("ESP8266-CCCCDDDD"));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void unknownDeviceIsNotFound() {
        when(deviceRepository.findByUniqueId("ESP8266-NOPE0000")).thenReturn(Optional.empty());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_DEVICE", "raw-key-a",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_DEVICE"))));

        assertThrows(ResourceNotFoundException.class, () -> service.getConfig("ESP8266-NOPE0000"));
    }
}
