package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.OtaDtos;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.entity.OtaUpdateJob;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.FirmwareReleaseRepository;
import com.freeutils.homeautomation.repository.OtaUpdateJobRepository;
import com.freeutils.homeautomation.security.EspAuthenticationFilter;
import com.freeutils.homeautomation.util.SemanticVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;

@Service
public class OtaUpdateService {

    private static final Logger log = LoggerFactory.getLogger(OtaUpdateService.class);

    private static final EnumSet<OtaUpdateJob.Status> ACTIVE_STATUSES = EnumSet.of(
            OtaUpdateJob.Status.AVAILABLE, OtaUpdateJob.Status.APPROVED,
            OtaUpdateJob.Status.DOWNLOADING, OtaUpdateJob.Status.INSTALLING);
    private static final int TOKEN_TTL_MINUTES = 15;
    /** Jobs stuck in DOWNLOADING/INSTALLING longer than this are considered stale. */
    private static final int STALE_JOB_TIMEOUT_MINUTES = 30;
    private static final String OTA_TARGET_DEVICE_TYPE = "ESP8266";

    private final OtaUpdateJobRepository jobRepository;
    private final FirmwareReleaseRepository releaseRepository;
    private final DeviceRepository deviceRepository;
    private final FirmwareReleaseService releaseService;
    private final PasswordEncoder passwordEncoder;
    private final String downloadBaseUrl;

    public OtaUpdateService(OtaUpdateJobRepository jobRepository,
                            FirmwareReleaseRepository releaseRepository,
                            DeviceRepository deviceRepository,
                            FirmwareReleaseService releaseService,
                            PasswordEncoder passwordEncoder,
                            @org.springframework.beans.factory.annotation.Value("${app.ota.download-base-url:https://homeautomationesp.freeutils.store}") String downloadBaseUrl,
                            @org.springframework.beans.factory.annotation.Value("${app.ota.allow-http:false}") boolean allowHttp) {
        this.jobRepository = jobRepository;
        this.releaseRepository = releaseRepository;
        this.deviceRepository = deviceRepository;
        this.releaseService = releaseService;
        this.passwordEncoder = passwordEncoder;
        this.downloadBaseUrl = validateDownloadBaseUrl(downloadBaseUrl, allowHttp);
    }

    public List<OtaDtos.DeviceOtaStatusResponse> getUserUpdates(Long ownerId) {
        List<Device> devices = deviceRepository.findByOwnerIdOrderByIdDesc(ownerId);
        List<Long> deviceIds = devices.stream().map(Device::getId).collect(java.util.stream.Collectors.toList());
        List<OtaUpdateJob> jobs = deviceIds.isEmpty()
                ? List.of()
                : jobRepository.findByDeviceIdInOrderByRequestedAtDesc(deviceIds);
        List<OtaDtos.DeviceOtaStatusResponse> results = new ArrayList<>();
        for (Device device : devices) {
            OtaUpdateJob job = jobs.stream().filter(j -> j.getDeviceId().equals(device.getId())).findFirst().orElse(null);
            results.add(toStatus(device, job));
        }
        return results;
    }

    public OtaDtos.DeviceOtaStatusResponse getUserUpdate(Long ownerId, Long deviceDbId) {
        Device device = deviceRepository.findByIdAndOwnerId(deviceDbId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        OtaUpdateJob job = jobRepository.findTopByDeviceIdOrderByRequestedAtDesc(device.getId()).orElse(null);
        return toStatus(device, job);
    }

    @Transactional
    public OtaDtos.JobActionResponse approve(Long ownerId, Long deviceDbId, Long jobId) {
        OtaUpdateJob job = ownedJob(ownerId, deviceDbId, jobId);
        if (job.getStatus() != OtaUpdateJob.Status.AVAILABLE
                && job.getStatus() != OtaUpdateJob.Status.CANCELLED
                && job.getStatus() != OtaUpdateJob.Status.FAILED) {
            throw new BadRequestException("Update is already active or completed");
        }
        FirmwareRelease release = releaseService.getActiveReleaseEntity(job.getFirmwareReleaseId());
        if (!SemanticVersion.isValid(release.getVersion())) {
            throw new BadRequestException("Invalid firmware version");
        }
        job.setStatus(OtaUpdateJob.Status.APPROVED);
        job.setApprovedAt(Instant.now());
        job.setFailureReason(null);
        jobRepository.save(job);
        return new OtaDtos.JobActionResponse(job.getId(), job.getStatus().name());
    }

    @Transactional
    public OtaDtos.JobActionResponse postpone(Long ownerId, Long deviceDbId, Long jobId) {
        OtaUpdateJob job = ownedJob(ownerId, deviceDbId, jobId);
        if (job.getStatus() != OtaUpdateJob.Status.AVAILABLE) {
            throw new BadRequestException("Only an available update can be postponed");
        }
        // Postponed updates remain AVAILABLE; explicitly recorded by clearing stale approval/timing data.
        job.setApprovedAt(null);
        job.setRequestedAt(Instant.now());
        jobRepository.save(job);
        return new OtaDtos.JobActionResponse(job.getId(), job.getStatus().name());
    }

    @Transactional
    public OtaDtos.JobActionResponse cancel(Long ownerId, Long deviceDbId, Long jobId) {
        OtaUpdateJob job = ownedJob(ownerId, deviceDbId, jobId);
        if (job.getStatus() != OtaUpdateJob.Status.AVAILABLE && job.getStatus() != OtaUpdateJob.Status.APPROVED) {
            throw new BadRequestException("Update cannot be cancelled in its current state");
        }
        job.setStatus(OtaUpdateJob.Status.CANCELLED);
        job.setCompletedAt(Instant.now());
        job.setDownloadTokenHash(null);
        job.setDownloadTokenExpiresAt(null);
        jobRepository.save(job);
        return new OtaDtos.JobActionResponse(job.getId(), job.getStatus().name());
    }

    @Transactional
    public OtaDtos.EspOtaCheckResponse espCheck(String deviceId) {
        Device device = requireEspDevice(deviceId);
        // Only APPROVED or DOWNLOADING jobs can trigger a download.
        // DOWNLOADING means an earlier download was interrupted; the device
        // can reconnect, get a fresh token, and retry.
        OtaUpdateJob job = jobRepository.findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(device.getId(),
                EnumSet.of(OtaUpdateJob.Status.APPROVED, OtaUpdateJob.Status.DOWNLOADING)).orElse(null);
        OtaDtos.EspOtaCheckResponse response = new OtaDtos.EspOtaCheckResponse();
        if (job == null) {
            response.setUpdateAvailable(false);
            return response;
        }
        FirmwareRelease release = releaseService.getActiveReleaseEntity(job.getFirmwareReleaseId());
        String installed = device.getFirmwareVersion();
        if (installed != null && SemanticVersion.isValid(installed)) {
            int cmp = SemanticVersion.compare(installed, release.getVersion());
            if (cmp == 0) {
                // Already installed – no update needed. Do not mark SUCCESS here;
                // reconciliation happens via reportVersion() or the scheduled cleaner.
                response.setUpdateAvailable(false);
                return response;
            }
            if (cmp > 0) {
                // Installed version is newer than the release; do not offer a downgrade.
                response.setUpdateAvailable(false);
                return response;
            }
            // cmp < 0: installed < release, proceed to offer update below.
        } else if (installed != null) {
            // Malformed stored version: log and treat as unknown, do not silently treat as 0.
            log.warn("Device {} has malformed firmware version '{}'; treating as update available", deviceId, installed);
        }

        String token = ensureDownloadToken(job);
        response.setUpdateAvailable(true);
        response.setJobId(job.getId());
        response.setVersion(release.getVersion());
        response.setSha256(release.getSha256());
        response.setSignature(release.getSignature());
        response.setSize(release.getFirmwareSize());
        response.setPriority(release.getPriority().name());
        response.setTargetDeviceType(release.getTargetDeviceType());
        response.setDownloadToken(token);
        response.setDownloadUrl(downloadBaseUrl + "/api/esp/ota/" + device.getUniqueId() + "/download/" + job.getId());
        return response;
    }

    @Transactional
    public void espReport(String deviceId, OtaDtos.EspOtaStatusReport report) {
        Device device = requireEspDevice(deviceId);
        OtaUpdateJob job = jobRepository.findByIdAndDeviceId(report.getJobId(), device.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Update job not found"));
        if (report.getStatus() == null) throw new BadRequestException("Status is required");

        String status = report.getStatus().trim().toUpperCase();
        if ("DOWNLOADING".equals(status)) {
            if (job.getStatus() != OtaUpdateJob.Status.APPROVED && job.getStatus() != OtaUpdateJob.Status.DOWNLOADING) {
                throw new BadRequestException("Unexpected status transition");
            }
            job.setStatus(OtaUpdateJob.Status.DOWNLOADING);
            if (job.getStartedAt() == null) job.setStartedAt(Instant.now());
        } else if ("INSTALLING".equals(status)) {
            if (job.getStatus() != OtaUpdateJob.Status.DOWNLOADING && job.getStatus() != OtaUpdateJob.Status.INSTALLING) {
                throw new BadRequestException("Unexpected status transition");
            }
            job.setStatus(OtaUpdateJob.Status.INSTALLING);
        } else if ("FAILED".equals(status)) {
            job.setStatus(OtaUpdateJob.Status.FAILED);
            job.setFailureReason(truncate(report.getFailureReason(), 1000));
            job.setCompletedAt(Instant.now());
            job.setDownloadTokenHash(null);
            job.setDownloadTokenExpiresAt(null);
        } else if ("SUCCESS".equals(status)) {
            FirmwareRelease release = releaseRepository.findById(job.getFirmwareReleaseId())
                    .orElseThrow(() -> new ResourceNotFoundException("Firmware release not found"));
            String installed = report.getInstalledVersion();
            if (installed == null || !installed.trim().equals(release.getVersion())) {
                job.setStatus(OtaUpdateJob.Status.FAILED);
                job.setFailureReason("Device reported an unexpected running version");
            } else {
                job.setStatus(OtaUpdateJob.Status.SUCCESS);
                device.setFirmwareVersion(release.getVersion());
                deviceRepository.save(device);
            }
            job.setCompletedAt(Instant.now());
            job.setDownloadTokenHash(null);
            job.setDownloadTokenExpiresAt(null);
        } else {
            throw new BadRequestException("Unsupported status");
        }
        jobRepository.save(job);
    }

    @Transactional
    public OtaDtos.EspVersionReportResponse reportVersion(String deviceId, String version) {
        Device device = requireEspDevice(deviceId);
        if (version == null || !SemanticVersion.isValid(version.trim())) {
            // Invalid/missing reported version: do not mutate DB state.
            return new OtaDtos.EspVersionReportResponse(null, device.getFirmwareVersion(), false, null, null);
        }
        String v = version.trim();
        boolean versionChanged = !v.equals(device.getFirmwareVersion());
        if (versionChanged) {
            device.setFirmwareVersion(v);
            deviceRepository.save(device);
        }
        // Reconcile any pending jobs whose target release matches the reported version.
        // This recovers from a missed SUCCESS report after reboot.
        List<OtaUpdateJob> pending = jobRepository.findByDeviceIdAndStatusIn(device.getId(),
                EnumSet.of(OtaUpdateJob.Status.AVAILABLE, OtaUpdateJob.Status.APPROVED,
                        OtaUpdateJob.Status.DOWNLOADING, OtaUpdateJob.Status.INSTALLING));
        boolean reconciled = false;
        for (OtaUpdateJob job : pending) {
            FirmwareRelease release = releaseRepository.findById(job.getFirmwareReleaseId()).orElse(null);
            if (release != null && release.getVersion().equals(v)) {
                job.setStatus(OtaUpdateJob.Status.SUCCESS);
                job.setCompletedAt(Instant.now());
                job.setDownloadTokenHash(null);
                job.setDownloadTokenExpiresAt(null);
                jobRepository.save(job);
                reconciled = true;
            }
        }
        // If unchanged and nothing was reconciled, this is an idempotent no-op (no DB write).
        if (!versionChanged && !reconciled) {
            log.debug("Version report for device {} is unchanged ({}); no-op", deviceId, v);
        }

        // Report back whether an eligible update is currently available for this device.
        // This does not bypass approval/token/signature/SHA checks; ESP still performs OTA check/download flow.
        boolean updateAvailable = false;
        String availableVersion = null;
        Long availableJobId = null;
        OtaUpdateJob candidate = jobRepository.findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(device.getId(),
                EnumSet.of(OtaUpdateJob.Status.APPROVED, OtaUpdateJob.Status.DOWNLOADING)).orElse(null);
        if (candidate != null) {
            FirmwareRelease release = releaseRepository.findById(candidate.getFirmwareReleaseId()).orElse(null);
            if (release != null && release.isActive()
                    && OTA_TARGET_DEVICE_TYPE.equalsIgnoreCase(release.getTargetDeviceType())) {
                String installed = device.getFirmwareVersion();
                boolean eligible = true;
                if (installed != null && SemanticVersion.isValid(installed) && SemanticVersion.isValid(release.getVersion())) {
                    eligible = SemanticVersion.compare(installed, release.getVersion()) < 0;
                } else if (installed == null) {
                    eligible = true; // unknown installed version: allow update path
                } else if (!SemanticVersion.isValid(installed)) {
                    eligible = true; // malformed stored version: treat as needing update/report reconciliation
                }
                if (eligible) {
                    updateAvailable = true;
                    availableVersion = release.getVersion();
                    availableJobId = candidate.getId();
                }
            }
        }
        return new OtaDtos.EspVersionReportResponse(v, device.getFirmwareVersion(), updateAvailable, availableVersion, availableJobId);
    }

    public FirmwareRelease authorizeDownload(String deviceId, Long jobId, String token) {
        Device device = requireEspDevice(deviceId);
        OtaUpdateJob job = jobRepository.findByIdAndDeviceId(jobId, device.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Update job not found"));
        if (job.getStatus() != OtaUpdateJob.Status.APPROVED && job.getStatus() != OtaUpdateJob.Status.DOWNLOADING) {
            throw new BadRequestException("Update is not approved for download");
        }
        if (job.getDownloadTokenHash() == null || job.getDownloadTokenExpiresAt() == null
                || job.getDownloadTokenExpiresAt().isBefore(Instant.now())
                || token == null || !passwordEncoder.matches(token, job.getDownloadTokenHash())) {
            throw new BadRequestException("Download authorization is invalid or expired");
        }
        return releaseService.getActiveReleaseEntity(job.getFirmwareReleaseId());
    }

    private Device requireEspDevice(String deviceId) {
        Device device = deviceRepository.findByUniqueId(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not registered"));
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean bootstrap = hasAuthority(auth, EspAuthenticationFilter.ROLE_ESP_BOOTSTRAP);
        boolean deviceAuth = hasAuthority(auth, EspAuthenticationFilter.ROLE_ESP_DEVICE);
        if (!bootstrap && !deviceAuth) {
            throw new com.freeutils.homeautomation.exception.UnauthorizedEspException("Missing ESP credentials");
        }
        if (deviceAuth) {
            String provided = auth.getCredentials() == null ? "" : auth.getCredentials().toString();
            String hash = device.getDeviceKeyHash();
            if (hash == null || hash.isBlank() || !passwordEncoder.matches(provided, hash)) {
                throw new com.freeutils.homeautomation.exception.UnauthorizedEspException("Invalid device key");
            }
        }
        // Bootstrap credentials were already validated in constant time by EspAuthenticationFilter.
        return device;
    }

    private boolean hasAuthority(Authentication authentication, String authority) {
        return authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream().anyMatch(a -> authority.equals(a.getAuthority()));
    }

    private OtaUpdateJob ownedJob(Long ownerId, Long deviceDbId, Long jobId) {
        deviceRepository.findByIdAndOwnerId(deviceDbId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        return jobRepository.findByIdAndDeviceId(jobId, deviceDbId)
                .orElseThrow(() -> new ResourceNotFoundException("Update job not found"));
    }

    private OtaDtos.DeviceOtaStatusResponse toStatus(Device device, OtaUpdateJob job) {
        OtaDtos.DeviceOtaStatusResponse response = new OtaDtos.DeviceOtaStatusResponse();
        response.setDeviceDbId(device.getId());
        response.setDeviceId(device.getUniqueId());
        response.setDeviceName(device.getName());
        response.setInstalledFirmwareVersion(device.getFirmwareVersion());
        if (job == null) {
            response.setStatus("NONE");
            return response;
        }
        FirmwareRelease release = releaseRepository.findById(job.getFirmwareReleaseId()).orElse(null);
        response.setJobId(job.getId());
        response.setStatus(job.getStatus().name());
        response.setRequestedAt(job.getRequestedAt());
        response.setApprovedAt(job.getApprovedAt());
        response.setCompletedAt(job.getCompletedAt());
        response.setFailureReason(job.getFailureReason());
        if (release != null) {
            response.setReleaseId(release.getId());
            response.setAvailableVersion(release.getVersion());
            response.setPriority(release.getPriority().name());
            response.setReleaseNotes(release.getReleaseNotes());
            response.setFirmwareSize(release.getFirmwareSize());
        }
        return response;
    }

    private String ensureDownloadToken(OtaUpdateJob job) {
        if (job.getDownloadTokenHash() != null && job.getDownloadTokenExpiresAt() != null
                && job.getDownloadTokenExpiresAt().isAfter(Instant.now().plus(1, ChronoUnit.MINUTES))) {
            // Do not return the raw token because only its hash is stored; issue a fresh token each check.
        }
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        job.setDownloadTokenHash(passwordEncoder.encode(token));
        job.setDownloadTokenExpiresAt(Instant.now().plus(TOKEN_TTL_MINUTES, ChronoUnit.MINUTES));
        jobRepository.save(job);
        return token;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    static String validateDownloadBaseUrl(String value, boolean allowHttp) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("app.ota.download-base-url is required");
        }
        try {
            java.net.URI uri = java.net.URI.create(value);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) {
                throw new IllegalStateException("app.ota.download-base-url is invalid");
            }
            String normalizedHost = host.toLowerCase(java.util.Locale.ROOT);
            if ("https".equalsIgnoreCase(scheme)) {
                if (!"homeautomationesp.freeutils.store".equals(normalizedHost)) {
                    throw new IllegalStateException("app.ota.download-base-url must use the production OTA domain");
                }
            } else if ("http".equalsIgnoreCase(scheme)) {
                if (!allowHttp || !isPrivateOrLocalHost(normalizedHost)) {
                    throw new IllegalStateException("app.ota.download-base-url must use HTTPS for production or an allowlisted local HTTP host");
                }
            } else {
                throw new IllegalStateException("app.ota.download-base-url uses an unsupported scheme");
            }
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("app.ota.download-base-url is invalid", e);
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static boolean isPrivateOrLocalHost(String host) {
        if ("localhost".equals(host)) return true;
        String[] parts = host.split("\\.");
        if (parts.length != 4) return false;
        int[] octets = new int[4];
        for (int i = 0; i < parts.length; i++) {
            try {
                octets[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return false;
            }
            if (octets[i] < 0 || octets[i] > 255) return false;
        }
        if (octets[0] == 192 && octets[1] == 168) return true;
        if (octets[0] == 10) return true;
        return octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31;
    }

    /**
     * Scheduled recovery for OTA jobs stuck in DOWNLOADING or INSTALLING.
     * An ESP that reboots mid-install without reporting SUCCESS leaves the job
     * in an active state. After the timeout, the job is marked FAILED so the
     * device can be re-offered the update on its next check (once version
     * reporting reconciles any already-installed version).
     */
    @Scheduled(fixedDelayString = "${app.ota.stale-job-scan-interval-ms:300000}")
    @Transactional
    public void recoverStaleJobs() {
        Instant cutoff = Instant.now().minus(STALE_JOB_TIMEOUT_MINUTES, ChronoUnit.MINUTES);
        // A job's timeout clock starts when the download/install actually begins
        // (startedAt), not when the job was created (requestedAt). A job may sit
        // APPROVED for days before the ESP starts downloading.
        List<OtaUpdateJob> stale = new ArrayList<>(
                jobRepository.findByStatusInAndStartedAtBefore(
                        EnumSet.of(OtaUpdateJob.Status.DOWNLOADING, OtaUpdateJob.Status.INSTALLING), cutoff));
        // Defensive: any DOWNLOADING/INSTALLING job with no startedAt (should not
        // happen, but if it does) times out from job creation time instead.
        List<OtaUpdateJob> staleNoStart = new ArrayList<>(
                jobRepository.findByStatusInAndRequestedAtBefore(
                        EnumSet.of(OtaUpdateJob.Status.DOWNLOADING, OtaUpdateJob.Status.INSTALLING), cutoff));
        staleNoStart.removeIf(j -> j.getStartedAt() != null);
        stale.addAll(staleNoStart);
        for (OtaUpdateJob job : stale) {
            log.warn("Stale OTA job {} (device {}, release {}) in status {} timed out; marking FAILED",
                    job.getId(), job.getDeviceId(), job.getFirmwareReleaseId(), job.getStatus());
            job.setStatus(OtaUpdateJob.Status.FAILED);
            job.setFailureReason("Job timed out without completion");
            job.setCompletedAt(Instant.now());
            job.setDownloadTokenHash(null);
            job.setDownloadTokenExpiresAt(null);
            jobRepository.save(job);
        }
    }
}
