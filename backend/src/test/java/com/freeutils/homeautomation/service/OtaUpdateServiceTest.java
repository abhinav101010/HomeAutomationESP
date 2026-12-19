package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.FirmwareReleaseRepository;
import com.freeutils.homeautomation.security.EspAuthenticationFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Tests for the simplified automatic OTA check (version reporting + update check).
 */
class OtaUpdateServiceTest {

    @TempDir
    java.nio.file.Path tempDir;

    private FirmwareReleaseRepository releaseRepository;
    private DeviceRepository deviceRepository;
    private PasswordEncoder passwordEncoder;
    private OtaUpdateService service;

    @BeforeEach
    void setUp() {
        releaseRepository = mock(FirmwareReleaseRepository.class);
        deviceRepository = mock(DeviceRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        service = new OtaUpdateService(releaseRepository, deviceRepository, passwordEncoder);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void sameVersionAsLatestReturnsNoUpdateAndNoDbWrite() {
        authenticateEspDevice();
        Device device = device("dev-1", "1.0.1");
        FirmwareRelease release = activeRelease("1.0.1", "ESP8266");
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(releaseRepository.findByActiveTrue()).thenReturn(List.of(release));

        OtaUpdateService.OtaCheckResult result = service.checkForUpdate("dev-1", "1.0.1");

        assertFalse(result.updateAvailable());
        assertEquals("1.0.1", result.currentVersion());
        assertEquals("1.0.1", result.latestVersion());
        assertNull(result.release());
        // Unchanged version: no database write.
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void olderVersionUpdatesDatabaseAndReturnsFirmware() {
        authenticateEspDevice();
        // Stored version differs from what the device now reports, so it is persisted.
        Device device = device("dev-1", null);
        FirmwareRelease release = activeRelease("1.0.1", "ESP8266");
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(releaseRepository.findByActiveTrue()).thenReturn(List.of(release));

        OtaUpdateService.OtaCheckResult result = service.checkForUpdate("dev-1", "1.0.0");

        assertTrue(result.updateAvailable());
        assertEquals("1.0.0", result.currentVersion());
        assertEquals("1.0.1", result.latestVersion());
        assertNotNull(result.release());
        assertEquals("1.0.1", result.release().version());
        assertEquals("ESP8266", result.release().targetDeviceType());
        // The reported version is persisted.
        assertEquals("1.0.0", device.getFirmwareVersion());
        verify(deviceRepository).save(device);
    }

    @Test
    void newerInstalledVersionNeverDowngrades() {
        authenticateEspDevice();
        Device device = device("dev-1", "1.0.2");
        FirmwareRelease release = activeRelease("1.0.1", "ESP8266");
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(releaseRepository.findByActiveTrue()).thenReturn(List.of(release));

        OtaUpdateService.OtaCheckResult result = service.checkForUpdate("dev-1", "1.0.2");

        assertFalse(result.updateAvailable());
        assertEquals("1.0.1", result.latestVersion());
        assertNull(result.release());
    }

    @Test
    void noPublishedReleaseReturnsNoUpdate() {
        authenticateEspDevice();
        Device device = device("dev-1", "1.0.0");
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(releaseRepository.findByActiveTrue()).thenReturn(List.of());

        OtaUpdateService.OtaCheckResult result = service.checkForUpdate("dev-1", "1.0.0");

        assertFalse(result.updateAvailable());
        assertNull(result.latestVersion());
        assertNull(result.release());
    }

    @Test
    void invalidFirmwareVersionIsRejected() {
        authenticateEspDevice();
        Device device = device("dev-1", "1.0.0");
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);

        assertThrows(BadRequestException.class, () -> service.checkForUpdate("dev-1", "v1.0"));
        assertThrows(BadRequestException.class, () -> service.checkForUpdate("dev-1", "1.0"));
        assertThrows(BadRequestException.class, () -> service.checkForUpdate("dev-1", ""));
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void unknownDeviceIdIsRejected() {
        authenticateEspDevice();
        when(deviceRepository.findByUniqueId("unknown")).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.checkForUpdate("unknown", "1.0.0"));
    }

    @Test
    void invalidDeviceAuthenticationIsRejected() {
        Device device = device("dev-1", "1.0.0");
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        // No ESP credentials in the security context.
        assertThrows(RuntimeException.class, () -> service.checkForUpdate("dev-1", "1.0.0"));
    }

    @Test
    void incompatibleTargetTypeIsNotOffered() {
        authenticateEspDevice();
        Device device = device("dev-1", "1.0.0");
        FirmwareRelease release = activeRelease("1.0.1", "ESP32");
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(releaseRepository.findByActiveTrue()).thenReturn(List.of(release));

        OtaUpdateService.OtaCheckResult result = service.checkForUpdate("dev-1", "1.0.0");

        assertFalse(result.updateAvailable());
        assertNull(result.release());
    }

    @Test
    void inactiveReleaseIsNotOffered() {
        authenticateEspDevice();
        Device device = device("dev-1", "1.0.0");
        FirmwareRelease release = activeRelease("1.0.1", "ESP8266");
        release.setActive(false);
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(releaseRepository.findByActiveTrue()).thenReturn(List.of());

        OtaUpdateService.OtaCheckResult result = service.checkForUpdate("dev-1", "1.0.0");

        assertFalse(result.updateAvailable());
    }

    @Test
    void deviceFirmwareVersionIsNotUpdatedBeforeInstall() {
        authenticateEspDevice();
        Device device = device("dev-1", "1.0.0");
        when(deviceRepository.findByUniqueId("dev-1")).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(releaseRepository.findByActiveTrue()).thenReturn(List.of());

        service.checkForUpdate("dev-1", "1.0.0");

        // Version stored equals what the ESP reported (running version), not a release.
        assertEquals("1.0.0", device.getFirmwareVersion());
        verify(deviceRepository, never()).save(any());
    }

    private void authenticateEspDevice() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "esp-device", "raw-device-key",
                Collections.singletonList(new SimpleGrantedAuthority(EspAuthenticationFilter.ROLE_ESP_DEVICE))));
    }

    private static Device device(String uniqueId, String version) {
        Device d = new Device();
        d.setUniqueId(uniqueId);
        d.setFirmwareVersion(version);
        d.setDeviceKeyHash("device-key-hash");
        return d;
    }

    private FirmwareRelease activeRelease(String version, String target) {
        FirmwareRelease r = new FirmwareRelease();
        r.setId(1L);
        r.setVersion(version);
        r.setTargetDeviceType(target);
        r.setActive(true);
        r.setFirmwareFilename("firmware.bin");
        r.setFirmwareSize(8L);
        r.setSha256("abc");
        r.setSignature("c2ln");
        try {
            java.nio.file.Path file = Files.createTempFile(tempDir, "fw", ".bin");
            Files.write(file, new byte[]{1, 2, 3});
            r.setFirmwarePath(file.toString());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return r;
    }
}
