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

    @Test
    void espCheckDoesNotMarkSuccessOnVersionMatch() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.2.0");
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        FirmwareRelease release = release(1L, "1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(
                eq(10L), org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(Optional.of(job));
        when(releaseService.getActiveReleaseEntity(1L)).thenReturn(release);

        OtaDtos.EspOtaCheckResponse response = service.espCheck(device.getUniqueId());

        assertFalse(response.isUpdateAvailable());
        // Job must NOT be transitioned to SUCCESS by a mere check
        assertEquals(OtaUpdateJob.Status.APPROVED, job.getStatus());
        assertNull(job.getCompletedAt());
        verify(jobRepository, never()).save(any());
    }

    @Test
    void espCheckRejectsDowngrade() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("2.0.0");
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        FirmwareRelease release = release(1L, "1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(
                eq(10L), org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(Optional.of(job));
        when(releaseService.getActiveReleaseEntity(1L)).thenReturn(release);

        OtaDtos.EspOtaCheckResponse response = service.espCheck(device.getUniqueId());

        assertFalse(response.isUpdateAvailable());
    }

    @Test
    void espCheckHandlesNullInstalledVersion() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion(null);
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
        assertEquals("1.2.0", response.getVersion());
    }

    @Test
    void espCheckHandlesMalformedInstalledVersion() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("not-a-version");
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
        assertEquals("1.2.0", response.getVersion());
    }

    @Test
    void espCheckReturnsDownloadingJobForInterruptedDownloadRetry() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.0.0");
        // A DOWNLOADING job means a previous download was interrupted.
        // espCheck() must return it so the device can get a fresh token and retry.
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.DOWNLOADING);
        job.setStartedAt(Instant.now().minus(5, ChronoUnit.MINUTES));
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
        assertNotNull(response.getDownloadToken());
    }

    @Test
    void reportVersionReconcilesPendingJobToSuccess() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        FirmwareRelease release = release(1L, "1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByDeviceIdAndStatusIn(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(List.of(job));
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OtaDtos.EspVersionReportResponse response = service.reportVersion(device.getUniqueId(), "1.2.0");

        assertEquals("1.2.0", device.getFirmwareVersion());
        assertEquals(OtaUpdateJob.Status.SUCCESS, job.getStatus());
        assertNotNull(job.getCompletedAt());
        assertNull(job.getDownloadTokenHash());
        assertNotNull(response);
        assertEquals("1.2.0", response.getReportedVersion());
        assertEquals("1.2.0", response.getInstalledFirmwareVersion());
        assertFalse(response.isUpdateAvailable());
        verify(deviceRepository).save(device);
        verify(jobRepository).save(job);
    }

    @Test
    void reportVersionIsIdempotentWhenVersionUnchangedAndNoPendingJobMatches() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByDeviceIdAndStatusIn(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(List.of());

        OtaDtos.EspVersionReportResponse response = service.reportVersion(device.getUniqueId(), "1.2.0");

        assertEquals("1.2.0", device.getFirmwareVersion());
        assertFalse(response.isUpdateAvailable());
        assertEquals("1.2.0", response.getInstalledFirmwareVersion());
        verify(deviceRepository, never()).save(any());
        verify(jobRepository, never()).save(any());
    }

    @Test
    void reportVersionUpdatesDatabaseWhenDeviceReportsNewerInstalledVersion() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.0.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByDeviceIdAndStatusIn(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(List.of());

        OtaDtos.EspVersionReportResponse response = service.reportVersion(device.getUniqueId(), "1.0.1");

        assertEquals("1.0.1", device.getFirmwareVersion());
        assertEquals("1.0.1", response.getInstalledFirmwareVersion());
        verify(deviceRepository).save(device);
    }

    @Test
    void reportVersionIndicatesUpdateAvailableForOlderInstalledVersion() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.0.0");
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        FirmwareRelease release = release(1L, "1.0.1");
        release.setActive(true);
        release.setTargetDeviceType("ESP8266");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByDeviceIdAndStatusIn(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(List.of());
        when(jobRepository.findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(Optional.of(job));
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        OtaDtos.EspVersionReportResponse response = service.reportVersion(device.getUniqueId(), "1.0.0");

        assertTrue(response.isUpdateAvailable());
        assertEquals("1.0.1", response.getAvailableVersion());
        assertEquals(99L, response.getJobId());
    }

    @Test
    void reportVersionDoesNotOfferDowngradeWhenInstalledIsNewer() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.0.2");
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        FirmwareRelease release = release(1L, "1.0.1");
        release.setActive(true);
        release.setTargetDeviceType("ESP8266");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByDeviceIdAndStatusIn(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(List.of());
        when(jobRepository.findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(Optional.of(job));
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        OtaDtos.EspVersionReportResponse response = service.reportVersion(device.getUniqueId(), "1.0.2");

        assertFalse(response.isUpdateAvailable());
        assertNull(response.getAvailableVersion());
    }

    @Test
    void reportVersionIgnoresNonMatchingRelease() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.0.0");
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        FirmwareRelease release = release(1L, "1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByDeviceIdAndStatusIn(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(List.of(job));
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        service.reportVersion(device.getUniqueId(), "2.0.0");

        assertEquals("2.0.0", device.getFirmwareVersion());
        // Version does not match the release, so job stays APPROVED
        assertEquals(OtaUpdateJob.Status.APPROVED, job.getStatus());
    }

    @Test
    void reportVersionRejectsInvalidVersion() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        device.setFirmwareVersion("1.0.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);

        service.reportVersion(device.getUniqueId(), "not-a-version");

        // Version should not be updated
        assertEquals("1.0.0", device.getFirmwareVersion());
        verify(deviceRepository, never()).save(any());
    }

    @Test
    void downloadAuthorizationRejectsCancelledJob() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.CANCELLED);
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));

        assertThrows(com.freeutils.homeautomation.exception.BadRequestException.class,
                () -> service.authorizeDownload(device.getUniqueId(), 99L, "any-token"));
    }

    @Test
    void staleJobRecoveryMarksDownloadingAsFailed() {
        authenticateEspDevice();
        OtaUpdateJob staleJob = job(99L, 10L, 1L, OtaUpdateJob.Status.DOWNLOADING);
        staleJob.setStartedAt(Instant.now().minus(40, ChronoUnit.MINUTES));
        OtaUpdateJob freshJob = job(100L, 11L, 2L, OtaUpdateJob.Status.INSTALLING);
        freshJob.setStartedAt(Instant.now().minus(5, ChronoUnit.MINUTES));
        when(jobRepository.findByStatusInAndStartedAtBefore(
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any(),
                org.mockito.ArgumentMatchers.<Instant>any()))
                .thenReturn(List.of(staleJob));
        when(jobRepository.findByStatusInAndRequestedAtBefore(
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any(),
                org.mockito.ArgumentMatchers.<Instant>any()))
                .thenReturn(List.of());
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.recoverStaleJobs();

        assertEquals(OtaUpdateJob.Status.FAILED, staleJob.getStatus());
        assertNotNull(staleJob.getFailureReason());
        assertNotNull(staleJob.getCompletedAt());
        assertEquals(OtaUpdateJob.Status.INSTALLING, freshJob.getStatus());
    }

    @Test
    void downloadAuthorizationRejectsExpiredToken() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        job.setDownloadTokenHash("hashed-token");
        job.setDownloadTokenExpiresAt(Instant.now().minus(1, ChronoUnit.MINUTES));
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));

        assertThrows(com.freeutils.homeautomation.exception.BadRequestException.class,
                () -> service.authorizeDownload(device.getUniqueId(), 99L, "any-token"));
    }

    @Test
    void espCheckPersistsDownloadToken() {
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
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OtaDtos.EspOtaCheckResponse response = service.espCheck(device.getUniqueId());

        assertTrue(response.isUpdateAvailable());
        assertNotNull(response.getDownloadToken());
        assertNotNull(job.getDownloadTokenHash());
        assertNotNull(job.getDownloadTokenExpiresAt());
        assertTrue(job.getDownloadTokenExpiresAt().isAfter(Instant.now()));
        verify(jobRepository).save(job);
    }

    @Test
    void authorizeDownloadSucceedsWithPersistedToken() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        String rawToken = "raw-token-value";
        when(passwordEncoder.encode(rawToken)).thenReturn("hashed-token");
        when(passwordEncoder.matches(rawToken, "hashed-token")).thenReturn(true);
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));
        FirmwareRelease release = release(1L, "1.2.0");
        when(releaseService.getActiveReleaseEntity(1L)).thenReturn(release);

        job.setDownloadTokenHash("hashed-token");
        job.setDownloadTokenExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));

        FirmwareRelease authorized = service.authorizeDownload(device.getUniqueId(), 99L, rawToken);
        assertEquals(release, authorized);
    }

    @Test
    void staleJobRecoveryUsesStartedAtNotRequestedAt() {
        authenticateEspDevice();
        OtaUpdateJob recentDownload = job(99L, 10L, 1L, OtaUpdateJob.Status.DOWNLOADING);
        recentDownload.setRequestedAt(Instant.now().minus(40, ChronoUnit.MINUTES));
        recentDownload.setStartedAt(Instant.now().minus(5, ChronoUnit.MINUTES));

        OtaUpdateJob staleDownload = job(100L, 11L, 2L, OtaUpdateJob.Status.DOWNLOADING);
        staleDownload.setRequestedAt(Instant.now().minus(5, ChronoUnit.MINUTES));
        staleDownload.setStartedAt(Instant.now().minus(40, ChronoUnit.MINUTES));

        OtaUpdateJob staleInstalling = job(101L, 12L, 3L, OtaUpdateJob.Status.INSTALLING);
        staleInstalling.setStartedAt(Instant.now().minus(40, ChronoUnit.MINUTES));

        when(jobRepository.findByStatusInAndStartedAtBefore(
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any(),
                org.mockito.ArgumentMatchers.<Instant>any()))
                .thenReturn(List.of(staleDownload, staleInstalling));
        when(jobRepository.findByStatusInAndRequestedAtBefore(
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any(),
                org.mockito.ArgumentMatchers.<Instant>any()))
                .thenReturn(List.of());
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.recoverStaleJobs();

        assertEquals(OtaUpdateJob.Status.DOWNLOADING, recentDownload.getStatus());
        assertEquals(OtaUpdateJob.Status.FAILED, staleDownload.getStatus());
        assertEquals(OtaUpdateJob.Status.FAILED, staleInstalling.getStatus());
        authenticateEspDevice();
        OtaUpdateJob staleJob = job(99L, 10L, 1L, OtaUpdateJob.Status.DOWNLOADING);
        staleJob.setStartedAt(null);
        staleJob.setRequestedAt(Instant.now().minus(40, ChronoUnit.MINUTES));

        when(jobRepository.findByStatusInAndStartedAtBefore(
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any(),
                org.mockito.ArgumentMatchers.<Instant>any()))
                .thenReturn(List.of());
        when(jobRepository.findByStatusInAndRequestedAtBefore(
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any(),
                org.mockito.ArgumentMatchers.<Instant>any()))
                .thenReturn(List.of(staleJob));
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.recoverStaleJobs();

        assertEquals(OtaUpdateJob.Status.FAILED, staleJob.getStatus());
    }

    @Test
    void staleJobRecoveryDoesNotTouchTerminalJobs() {
        authenticateEspDevice();
        OtaUpdateJob successJob = job(99L, 10L, 1L, OtaUpdateJob.Status.SUCCESS);
        successJob.setStartedAt(Instant.now().minus(40, ChronoUnit.MINUTES));
        OtaUpdateJob failedJob = job(100L, 11L, 2L, OtaUpdateJob.Status.FAILED);
        failedJob.setStartedAt(Instant.now().minus(40, ChronoUnit.MINUTES));
        OtaUpdateJob cancelledJob = job(101L, 12L, 3L, OtaUpdateJob.Status.CANCELLED);
        cancelledJob.setStartedAt(Instant.now().minus(40, ChronoUnit.MINUTES));

        when(jobRepository.findByStatusInAndStartedAtBefore(
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any(),
                org.mockito.ArgumentMatchers.<Instant>any()))
                .thenReturn(List.of());
        when(jobRepository.findByStatusInAndRequestedAtBefore(
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any(),
                org.mockito.ArgumentMatchers.<Instant>any()))
                .thenReturn(List.of());
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.recoverStaleJobs();

        assertEquals(OtaUpdateJob.Status.SUCCESS, successJob.getStatus());
        assertEquals(OtaUpdateJob.Status.FAILED, failedJob.getStatus());
        assertEquals(OtaUpdateJob.Status.CANCELLED, cancelledJob.getStatus());
        verify(jobRepository, never()).save(successJob);
        verify(jobRepository, never()).save(failedJob);
        verify(jobRepository, never()).save(cancelledJob);
    }

    @Test
    void reportVersionDoesNotOverwriteSuccessJob() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        FirmwareRelease release = release(1L, "1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        // SUCCESS is not in ACTIVE_STATUSES, so it won't be returned
        when(jobRepository.findByDeviceIdAndStatusIn(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(List.of());
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        service.reportVersion(device.getUniqueId(), "1.2.0");

        assertEquals("1.2.0", device.getFirmwareVersion());
    }

    @Test
    void reportVersionDoesNotMatchNonEqualVersion() {
        authenticateEspDevice();
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.APPROVED);
        FirmwareRelease release = release(1L, "1.2.0");
        when(deviceRepository.findByUniqueId(device.getUniqueId())).thenReturn(Optional.of(device));
        when(passwordEncoder.matches("raw-device-key", "device-key-hash")).thenReturn(true);
        when(jobRepository.findByDeviceIdAndStatusIn(eq(10L),
                org.mockito.ArgumentMatchers.<java.util.Collection<OtaUpdateJob.Status>>any()))
                .thenReturn(List.of(job));
        when(releaseRepository.findById(1L)).thenReturn(Optional.of(release));

        service.reportVersion(device.getUniqueId(), "1.1.0");

        assertEquals(OtaUpdateJob.Status.APPROVED, job.getStatus());
        assertEquals("1.1.0", device.getFirmwareVersion());
    }

    @Test
    void approveAllowsFailedToApprovedForRetry() {
        authenticateUser(42L);
        Device device = device(10L, 42L);
        OtaUpdateJob job = job(99L, 10L, 1L, OtaUpdateJob.Status.FAILED);
        job.setFailureReason("Previous download failed");
        when(deviceRepository.findByIdAndOwnerId(10L, 42L)).thenReturn(Optional.of(device));
        when(jobRepository.findByIdAndDeviceId(99L, 10L)).thenReturn(Optional.of(job));
        FirmwareRelease release = release(1L, "1.2.0");
        when(releaseService.getActiveReleaseEntity(1L)).thenReturn(release);
        when(jobRepository.save(any(OtaUpdateJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.approve(42L, 10L, 99L);

        assertEquals("APPROVED", response.getStatus());
        assertEquals(OtaUpdateJob.Status.APPROVED, job.getStatus());
        assertNull(job.getFailureReason());
        assertNotNull(job.getApprovedAt());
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
