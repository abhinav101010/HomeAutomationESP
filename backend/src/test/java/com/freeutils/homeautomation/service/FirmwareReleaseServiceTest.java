package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.entity.OtaUpdateJob;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ConflictException;
import com.freeutils.homeautomation.ota.AdminGuard;
import com.freeutils.homeautomation.ota.FirmwareSigner;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.FirmwareReleaseRepository;
import com.freeutils.homeautomation.repository.OtaUpdateJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class FirmwareReleaseServiceTest {

    @TempDir
    Path storageDir;

    private FirmwareReleaseRepository releaseRepository;
    private OtaUpdateJobRepository jobRepository;
    private DeviceRepository deviceRepository;
    private AdminGuard adminGuard;
    private FirmwareSigner signer;
    private FirmwareReleaseService service;

    @BeforeEach
    void setUp() {
        releaseRepository = mock(FirmwareReleaseRepository.class);
        jobRepository = mock(OtaUpdateJobRepository.class);
        deviceRepository = mock(DeviceRepository.class);
        adminGuard = mock(AdminGuard.class);
        signer = mock(FirmwareSigner.class);
        when(signer.isConfigured()).thenReturn(true);
        when(signer.signFirmware(any(byte[].class))).thenReturn("c2lnbmF0dXJl");
        when(releaseRepository.save(any(FirmwareRelease.class))).thenAnswer(invocation -> {
            FirmwareRelease release = invocation.getArgument(0);
            if (release.getId() == null) release.setId(1L);
            return release;
        });
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service = new FirmwareReleaseService(releaseRepository, jobRepository, deviceRepository, adminGuard,
                signer, storageDir.toString(), "https://homeautomationesp.freeutils.store", "ESP8266", false);
    }

    @Test
    void uploadComputesSha256AndStoresSignatureOutsideWebRoot() throws Exception {
        byte[] firmware = new byte[]{(byte) 0xE9, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07};
        MockMultipartFile file = new MockMultipartFile("file", "firmware.bin",
                "application/octet-stream", firmware);
        when(releaseRepository.existsByVersion("1.2.0")).thenReturn(false);

        var response = service.upload(file, "1.2.0", "RECOMMENDED", "notes", null);

        ArgumentCaptor<FirmwareRelease> captor = ArgumentCaptor.forClass(FirmwareRelease.class);
        verify(releaseRepository).save(captor.capture());
        FirmwareRelease release = captor.getValue();
        assertEquals("1.2.0", release.getVersion());
        assertEquals("ESP8266", release.getTargetDeviceType());
        assertFalse(release.isActive());
        assertNotEquals("c2lnbmF0dXJl", release.getSha256());
        assertEquals(64, release.getSha256().length());
        assertEquals("c2lnbmF0dXJl", release.getSignature());
        assertTrue(Files.exists(Path.of(release.getFirmwarePath())));
        assertArrayEquals(firmware, Files.readAllBytes(Path.of(release.getFirmwarePath())));
        assertTrue(release.getFirmwarePath().startsWith(storageDir.toString()));
        assertEquals(release.getSha256(), response.getSha256());
    }

    @Test
    void uploadRejectsDuplicateVersion() {
        when(releaseRepository.existsByVersion("1.2.0")).thenReturn(true);
        MockMultipartFile file = new MockMultipartFile("file", "firmware.bin",
                "application/octet-stream", new byte[]{(byte) 0xE9, 1, 2, 3, 4, 5, 6, 7});
        assertThrows(ConflictException.class,
                () -> service.upload(file, "1.2.0", "OPTIONAL", "", "ESP8266"));
        verify(signer, never()).signFirmware(any());
    }

    @Test
    void uploadRejectsInvalidSemanticVersion() {
        MockMultipartFile file = new MockMultipartFile("file", "firmware.bin",
                "application/octet-stream", new byte[]{(byte) 0xE9, 1, 2, 3, 4, 5, 6, 7});
        assertThrows(BadRequestException.class,
                () -> service.upload(file, "v1.2", "OPTIONAL", "", "ESP8266"));
    }

    @Test
    void uploadRequiresConfiguredSigningKey() {
        when(signer.isConfigured()).thenReturn(false);
        MockMultipartFile file = new MockMultipartFile("file", "firmware.bin",
                "application/octet-stream", new byte[]{(byte) 0xE9, 1, 2, 3, 4, 5, 6, 7});
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.upload(file, "1.2.0", "OPTIONAL", "", "ESP8266"));
        assertTrue(ex.getMessage().contains("signing key"));
    }

    @Test
    void publishCreatesAvailableJobForRegisteredDevices() {
        FirmwareRelease release = release(1L, "1.2.0", true);
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));
        when(releaseRepository.findByActiveTrue()).thenReturn(List.of());
        Device device = device(10L, 42L);
        when(deviceRepository.findAll()).thenReturn(List.of(device));
        when(jobRepository.findTopByDeviceIdAndFirmwareReleaseIdOrderByRequestedAtDesc(10L, 1L))
                .thenReturn(Optional.empty());
        when(jobRepository.findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(
                eq(10L), org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(Optional.empty());

        service.setActive(1L, true);

        ArgumentCaptor<OtaUpdateJob> captor = ArgumentCaptor.forClass(OtaUpdateJob.class);
        verify(jobRepository).save(captor.capture());
        assertEquals(10L, captor.getValue().getDeviceId());
        assertEquals(1L, captor.getValue().getFirmwareReleaseId());
        assertEquals(OtaUpdateJob.Status.AVAILABLE, captor.getValue().getStatus());
    }

    @Test
    void downloadBaseUrlValidation_allowsProductionHttps() {
        assertEquals("https://homeautomationesp.freeutils.store",
                FirmwareReleaseService.validateDownloadBaseUrl("https://homeautomationesp.freeutils.store/", false));
    }

    @Test
    void downloadBaseUrlValidation_allowsLocalHttpWhenExplicitlyEnabled() {
        assertEquals("http://192.168.1.2:18080",
                FirmwareReleaseService.validateDownloadBaseUrl("http://192.168.1.2:18080/", true));
        assertEquals("http://localhost:18080",
                OtaUpdateService.validateDownloadBaseUrl("http://localhost:18080", true));
        assertEquals("http://10.0.0.5:18080",
                OtaUpdateService.validateDownloadBaseUrl("http://10.0.0.5:18080", true));
        assertEquals("http://172.16.0.10:18080",
                OtaUpdateService.validateDownloadBaseUrl("http://172.16.0.10:18080", true));
        assertEquals("http://172.31.255.255:18080",
                OtaUpdateService.validateDownloadBaseUrl("http://172.31.255.255:18080", true));
    }

    @Test
    void downloadBaseUrlValidation_rejectsLocalHttpWhenNotEnabled() {
        assertThrows(IllegalStateException.class,
                () -> FirmwareReleaseService.validateDownloadBaseUrl("http://192.168.1.2:18080", false));
    }

    @Test
    void downloadBaseUrlValidation_rejectsPublicHttpEvenWhenEnabled() {
        assertThrows(IllegalStateException.class,
                () -> FirmwareReleaseService.validateDownloadBaseUrl("http://example.com/firmware", true));
        assertThrows(IllegalStateException.class,
                () -> OtaUpdateService.validateDownloadBaseUrl("http://64.227.137.101:8080", true));
    }

    @Test
    void downloadBaseUrlValidation_rejectsIncorrectHttpsHost() {
        assertThrows(IllegalStateException.class,
                () -> FirmwareReleaseService.validateDownloadBaseUrl("https://example.com", false));
    }

    @Test
    void downloadBaseUrlValidation_rejectsInvalidOrUnsupportedUrls() {
        assertThrows(IllegalStateException.class,
                () -> FirmwareReleaseService.validateDownloadBaseUrl("not-a-url", false));
        assertThrows(IllegalStateException.class,
                () -> OtaUpdateService.validateDownloadBaseUrl("ftp://homeautomationesp.freeutils.store", false));
    }

    private static FirmwareRelease release(long id, String version, boolean active) {
        FirmwareRelease release = new FirmwareRelease();
        release.setId(id);
        release.setVersion(version);
        release.setActive(active);
        return release;
    }

    private static Device device(long id, long ownerId) {
        Device device = new Device();
        device.setId(id);
        device.setOwnerId(ownerId);
        return device;
    }
}
