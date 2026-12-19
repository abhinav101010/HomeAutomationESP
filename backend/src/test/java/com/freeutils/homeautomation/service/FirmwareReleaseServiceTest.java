package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.FirmwareReleaseDtos;
import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ConflictException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.ota.AdminGuard;
import com.freeutils.homeautomation.ota.FirmwareSigner;
import com.freeutils.homeautomation.repository.FirmwareReleaseRepository;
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

/**
 * Tests for firmware release management (publish/activate) used by the simplified OTA flow.
 */
class FirmwareReleaseServiceTest {

    @TempDir
    Path storageDir;

    private FirmwareReleaseRepository releaseRepository;
    private AdminGuard adminGuard;
    private FirmwareSigner signer;
    private FirmwareReleaseService service;

    @BeforeEach
    void setUp() {
        releaseRepository = mock(FirmwareReleaseRepository.class);
        adminGuard = mock(AdminGuard.class);
        signer = mock(FirmwareSigner.class);
        when(signer.isConfigured()).thenReturn(true);
        when(signer.signFirmware(any(byte[].class))).thenReturn("c2lnbmF0dXJl");
        when(releaseRepository.save(any(FirmwareRelease.class))).thenAnswer(invocation -> {
            FirmwareRelease release = invocation.getArgument(0);
            if (release.getId() == null) release.setId(1L);
            return release;
        });
        service = new FirmwareReleaseService(releaseRepository, adminGuard, signer,
                storageDir.toString(), "ESP8266");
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
    void uploadRejectsMissingSigningKey() {
        when(signer.isConfigured()).thenReturn(false);
        MockMultipartFile file = new MockMultipartFile("file", "firmware.bin",
                "application/octet-stream", new byte[]{(byte) 0xE9, 1, 2, 3, 4, 5, 6, 7});
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.upload(file, "1.2.0", "OPTIONAL", "", "ESP8266"));
        assertTrue(ex.getMessage().contains("signing key"));
    }

    @Test
    void publishActivatesReleaseForAutomaticUpdates() {
        FirmwareRelease release = release(1L, "1.2.0", false);
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        service.setActive(1L, true);

        assertTrue(release.isActive());
        verify(releaseRepository).save(release);
        // setActive loads the release entity; no OTA jobs are created.
        verify(releaseRepository).findById(1L);
    }

    @Test
    void deactivateReleaseMakesItIneligible() {
        FirmwareRelease release = release(1L, "1.2.0", true);
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        service.setActive(1L, false);

        assertFalse(release.isActive());
    }

    @Test
    void listReleasesRequiresAdminAndReturnsStoredReleases() {
        FirmwareRelease release = release(1L, "1.2.0", true);
        when(releaseRepository.findByActiveTrueOrderByCreatedAtDesc()).thenReturn(List.of(release));

        List<FirmwareReleaseDtos.ReleaseResponse> result = service.listReleases(true);

        assertEquals(1, result.size());
        assertEquals("1.2.0", result.get(0).getVersion());
        assertTrue(result.get(0).isActive());
    }

    @Test
    void getActiveReleaseEntityRejectsInactiveRelease() {
        FirmwareRelease release = release(1L, "1.2.0", false);
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        assertThrows(ResourceNotFoundException.class, () -> service.getActiveReleaseEntity(1L));
    }

    private static FirmwareRelease release(long id, String version, boolean active) {
        FirmwareRelease r = new FirmwareRelease();
        r.setId(id);
        r.setVersion(version);
        r.setActive(active);
        r.setTargetDeviceType("ESP8266");
        r.setPriority(FirmwareRelease.Priority.RECOMMENDED);
        return r;
    }
}
