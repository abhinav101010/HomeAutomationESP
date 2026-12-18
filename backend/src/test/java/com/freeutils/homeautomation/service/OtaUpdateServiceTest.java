package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.OtaDtos;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.entity.OtaUpdateJob;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.FirmwareReleaseRepository;
import com.freeutils.homeautomation.repository.OtaUpdateJobRepository;
import com.freeutils.homeautomation.security.EspAuthenticationFilter;
import com.freeutils.homeautomation.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class OtaUpdateServiceTest {

    private OtaUpdateJobRepository jobRepository;
    private FirmwareReleaseRepository releaseRepository;
    private DeviceRepository deviceRepository;
    private FirmwareReleaseService releaseService;
    private PasswordEncoder passwordEncoder;
    private OtaUpdateService service;

    @BeforeEach
    void setUp() {
        jobRepository = mock(OtaUpdateJobRepository.class);
        releaseRepository = mock(FirmwareReleaseRepository.class);
        deviceRepository = mock(DeviceRepository.class);
        releaseService = mock(FirmwareReleaseService.class);
        passwordEncoder = mock(PasswordEncoder.class);
        when(passwordEncoder.encode(anyString())).thenReturn("hashed-token");
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service = new OtaUpdateService(jobRepository, releaseRepository, deviceRepository,
                releaseService, passwordEncoder, "https://homeautomationesp.freeutils.store", false);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void approveRequiresOwnershipAndActiveRelease() {
        authenticateUser(42L);
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.AVAILABLE);
        when(deviceRepository.findByIdAndOwnerId(10L, 42L)).thenReturn(Optional.of(device));
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));
        FirmwareRelease release = release(1L, "1.2.0");
        when(releaseService.getActiveReleaseEntity(1L)).thenReturn(release);

        var response = service.approve(42L, 10L, 99L);

        assertEquals("APPROVED", response.getStatus());
        assertEquals(OtaUpdateJob.Status.APPROVED, job.getStatus());
        assertNotNull(job.getApprovedAt());
    }

    @Test
    void approveRejectsAnotherUsersDevice() {
        authenticateUser(7L);
        when(deviceRepository.findByIdAndOwnerId(10L, 7L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.approve(7L, 10L, 99L));
        verify(jobRepository, never()).findByIdAndDeviceId(any(), any());
    }

    @Test
    void postponeKeepsJobVisibleAndAvailable() {
        authenticateUser(42L);
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.AVAILABLE);
        when(deviceRepository.findByIdAndOwnerId(10L, 42L)).thenReturn(Optional.of(device));
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));

        var response = service.postpone(42L, 10L, 99L);

        assertEquals("AVAILABLE", response.getStatus());
        assertEquals(OtaUpdateJob.Status.AVAILABLE, job.getStatus());
    }

    @Test
    void espCheckReturnsSignedUpdateAndScopedDownloadUrl() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.0.0");
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        FirmwareRelease release = release(1L, "1.2.0");
        release.setSha256("abc");
        release.setSignature("c2ln");
        release.setFirmwareSize(123L);
        release.setPriority(FirmwareRelease.Priority.CRITICAL);
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(
                eq(10L), org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(Optional.of(job));
        when(releaseService.getActiveReleaseEntity(1L)).thenReturn(release);

        OtaDtos.EspOtaCheckResponse response = service.espCheck(device.getUniqueId());

        assertTrue(response.isUpdateAvailable());
        assertEquals(99L, response.getJobId());
        assertEquals("1.2.0", response.getVersion());
        assertEquals("abc", response.getSha256());
        assertEquals("c2ln", response.getSignature());
        assertEquals("hashed-token", job.getDownloadTokenHash());
        assertEquals("https://homeautomationesp.freeutils.store/api/esp/ota/" + device.getUniqueId() + "/download/99",
                response.getDownloadUrl());
        assertNotNull(response.getDownloadToken());
    }

    @Test
    void downloadAuthorizationRejectsInvalidToken() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        job.setDownloadTokenHash("hashed-token");
        job.setDownloadTokenExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));

        assertThrows(com.freeutils.homeautomation.exception.BadRequestException.class,
                () -> service.authorizeDownload(device.getUniqueId(), 99L, "wrong-token"));
    }

    @Test
    void successReportUpdatesInstalledVersion() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.INSTALLING);
        FirmwareRelease release = release(1L, "1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        OtaDtos.EspOtaStatusReport report = new OtaDtos.EspOtaStatusReport();
        report.setJobId(99L);
        report.setStatus("SUCCESS");
        report.setInstalledVersion("1.2.0");
        service.espReport(device.getUniqueId(), report);

        assertEquals(OtaUpdateJob.Status.SUCCESS, job.getStatus());
        assertEquals("1.2.0", device.getFirmwareVersion());
        verify(deviceRepository).save(device);
    }

    @Test
    void successReportRejectsUnexpectedInstalledVersion() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.INSTALLING);
        FirmwareRelease release = release(1L, "1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        OtaDtos.EspOtaStatusReport report = new OtaDtos.EspOtaStatusReport();
        report.setJobId(99L);
        report.setStatus("SUCCESS");
        report.setInstalledVersion("1.0.0");
        service.espReport(device.getUniqueId(), report);

        assertEquals(OtaUpdateJob.Status.FAILED, job.getStatus());
        assertNotNull(job.getFailureReason());
        assertNull(device.getFirmwareVersion());
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void downloadBaseUrlValidation_allowsProductionHttpsWithTrailingSlash() {
        assertEquals("https://homeautomationesp.freeutils.store",
                OtaUpdateService.validateDownloadBaseUrl("https://homeautomationesp.freeutils.store/", false));
    }

    @Test
    void downloadBaseUrlValidation_rejectsPublicHttpEvenWhenEnabled() {
        assertThrows(IllegalStateException.class,
                () -> OtaUpdateService.validateDownloadBaseUrl("http://homeautomationesp.freeutils.store", true));
    }

    private void authenticateUser(long userId) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, "phone", "name"), null, Collections.emptyList()));
    }

    private void authenticateEspDevice() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "esp-device", "raw-device-key",
                List.of(new SimpleGrantedAuthority(EspAuthenticationFilter.ROLE_ESP_DEVICE))));
    }

    private static Device device(long id, long ownerId) {
        Device device = new Device();
        device.setId(id);
        device.setOwnerId(ownerId);
        device.setUniqueId("ESP8266-TEST");
        device.setDeviceKeyHash("device-key-hash");
        return device;
    }

    private static OtaUpdateJob job(long id, long deviceId, long releaseId, OtaUpdateJob.Status status) {
        OtaUpdateJob job = new OtaUpdateJob();
        job.setId(id);
        job.setDeviceId(deviceId);
        job.setFirmwareReleaseId(releaseId);
        job.setStatus(status);
        job.setRequestedAt(Instant.now());
        return job;
    }

    private static FirmwareRelease release(long id, String version) {
        FirmwareRelease release = new FirmwareRelease();
        release.setId(id);
        release.setVersion(version);
        release.setPriority(FirmwareRelease.Priority.RECOMMENDED);
        return release;
    }
}
