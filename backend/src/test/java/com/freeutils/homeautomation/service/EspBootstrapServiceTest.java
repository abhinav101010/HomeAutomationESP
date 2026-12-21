package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.EspConfigResponse;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.exception.UnauthorizedEspException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Regression tests for ESP HTTP bootstrap (/api/esp/config/{deviceId} with ROLE_ESP_BOOTSTRAP).
 * These protect the bootstrap contract while TCP code remains untouched.
 */
class EspBootstrapServiceTest {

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
        device.setUniqueId("ESP8266-BOOT1");
        device.setSsid("wifi");
        device.setWifiPassword("wifi-pass");
        device.setStatus("0101");
        device.setDeviceKeyHash(null);
        device.setHttpDeviceKeyHash(null);

        SecurityContextHolder.clearContext();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("esp-ROLE_ESP_BOOTSTRAP", "bootstrap-secret",
                        List.of(new SimpleGrantedAuthority("ROLE_ESP_BOOTSTRAP"))));
    }

    @Test
    void successfulBootstrapRotatesDeviceKeyAndProvisionsHttpDeviceKey() {
        when(deviceRepository.findByUniqueId("ESP8266-BOOT1")).thenReturn(Optional.of(device));
        when(passwordEncoder.encode(anyString())).thenAnswer(inv -> "bcrypt:" + inv.getArgument(0));
        when(deviceRepository.save(any(Device.class))).thenAnswer(inv -> inv.getArgument(0));

        ResponseEntity<ApiResponse<EspConfigResponse>> result = service.getConfig("ESP8266-BOOT1");

        assertEquals(200, result.getStatusCode().value());
        ApiResponse<EspConfigResponse> body = result.getBody();
        assertNotNull(body);
        assertTrue(body.isSuccess());
        EspConfigResponse data = body.getData();
        assertNotNull(data);
        assertEquals("ESP8266-BOOT1", data.getDeviceId());
        assertEquals("wifi", data.getSsid());
        assertEquals("wifi-pass", data.getPassword());
        assertEquals("0101", data.getD_status());
        assertNotNull(data.getDeviceKey(), "bootstrap must return newly issued device key");
        assertFalse(data.getDeviceKey().isBlank());
        assertNotNull(data.getHttpDeviceKey(), "bootstrap must provision/return HTTP device key");
        assertFalse(data.getHttpDeviceKey().isBlank());
        assertNotEquals(data.getDeviceKey(), data.getHttpDeviceKey(), "device key and HTTP device key must differ");

        // Stored values are hashes, not raw keys.
        assertNotNull(device.getDeviceKeyHash());
        assertNotNull(device.getHttpDeviceKeyHash());
        assertTrue(device.getDeviceKeyHash().startsWith("bcrypt:"));
        assertTrue(device.getHttpDeviceKeyHash().startsWith("bcrypt:"));
        assertNotEquals(data.getDeviceKey(), device.getDeviceKeyHash());
        assertNotEquals(data.getHttpDeviceKey(), device.getHttpDeviceKeyHash());
        verify(deviceRepository, atLeast(2)).save(device); // device key rotation + http key provisioning
    }

    @Test
    void unknownDeviceIdReturnsNotFound() {
        when(deviceRepository.findByUniqueId("ESP8266-NOPE")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.getConfig("ESP8266-NOPE"));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void repeatedBootstrapRotatesKeysEachTime() {
        when(deviceRepository.findByUniqueId("ESP8266-BOOT1")).thenReturn(Optional.of(device));
        when(passwordEncoder.encode(anyString())).thenAnswer(inv -> "bcrypt:" + inv.getArgument(0));
        when(deviceRepository.save(any(Device.class))).thenAnswer(inv -> inv.getArgument(0));

        EspConfigResponse first = service.getConfig("ESP8266-BOOT1").getBody().getData();
        String firstHash = device.getDeviceKeyHash();
        String firstHttpHash = device.getHttpDeviceKeyHash();
        EspConfigResponse second = service.getConfig("ESP8266-BOOT1").getBody().getData();

        assertNotEquals(first.getDeviceKey(), second.getDeviceKey());
        assertNotEquals(first.getHttpDeviceKey(), second.getHttpDeviceKey());
        assertNotEquals(firstHash, device.getDeviceKeyHash());
        assertNotEquals(firstHttpHash, device.getHttpDeviceKeyHash());
    }

    @Test
    void databasePersistenceFailurePropagatesAsServerErrorCause() {
        when(deviceRepository.findByUniqueId("ESP8266-BOOT1")).thenReturn(Optional.of(device));
        when(passwordEncoder.encode(anyString())).thenAnswer(inv -> "bcrypt:" + inv.getArgument(0));
        when(deviceRepository.save(any(Device.class)))
                .thenThrow(new DataAccessResourceFailureException("DB unavailable"));

        assertThrows(DataAccessResourceFailureException.class, () -> service.getConfig("ESP8266-BOOT1"));
    }

    @Test
    void missingBootstrapAuthorityIsRejected() {
        when(deviceRepository.findByUniqueId("ESP8266-BOOT1")).thenReturn(Optional.of(device));
        SecurityContextHolder.clearContext(); // no auth

        assertThrows(UnauthorizedEspException.class, () -> service.getConfig("ESP8266-BOOT1"));
        verify(deviceRepository, never()).save(any());
    }
}
