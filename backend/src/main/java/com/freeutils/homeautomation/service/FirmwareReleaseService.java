package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.FirmwareReleaseDtos;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.entity.OtaUpdateJob;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ConflictException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.ota.AdminGuard;
import com.freeutils.homeautomation.ota.FirmwareSigner;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.FirmwareReleaseRepository;
import com.freeutils.homeautomation.repository.OtaUpdateJobRepository;
import com.freeutils.homeautomation.util.SemanticVersion;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
public class FirmwareReleaseService {

    private static final long MAX_FIRMWARE_BYTES = 1024L * 1024L; // 1 MB max (fits 4MB/1MB flash layout)
    private static final String DEFAULT_TARGET_TYPE = "ESP8266";

    private final FirmwareReleaseRepository releaseRepository;
    private final OtaUpdateJobRepository jobRepository;
    private final DeviceRepository deviceRepository;
    private final AdminGuard adminGuard;
    private final FirmwareSigner signer;
    private final Path storageDirectory;
    private final String downloadBaseUrl;
    private final String targetDeviceType;

    public FirmwareReleaseService(FirmwareReleaseRepository releaseRepository,
                                  OtaUpdateJobRepository jobRepository,
                                  DeviceRepository deviceRepository,
                                  AdminGuard adminGuard,
                                  FirmwareSigner signer,
                                  @Value("${app.ota.storage-dir:/var/lib/homeautomation/firmware}") String storageDir,
                                  @Value("${app.ota.download-base-url:https://homeautomationesp.freeutils.store}") String downloadBaseUrl,
                                  @Value("${app.ota.target-device-type:ESP8266}") String targetDeviceType,
                                  @Value("${app.ota.allow-http:false}") boolean allowHttp) {
        this.releaseRepository = releaseRepository;
        this.jobRepository = jobRepository;
        this.deviceRepository = deviceRepository;
        this.adminGuard = adminGuard;
        this.signer = signer;
        this.storageDirectory = Paths.get(storageDir);
        this.downloadBaseUrl = validateDownloadBaseUrl(downloadBaseUrl, allowHttp);
        this.targetDeviceType = targetDeviceType;
    }

    public List<FirmwareReleaseDtos.ReleaseResponse> listReleases(boolean activeOnly) {
        adminGuard.requireAdmin();
        List<FirmwareRelease> releases = activeOnly
                ? releaseRepository.findByActiveTrueOrderByCreatedAtDesc()
                : releaseRepository.findAllByOrderByCreatedAtDesc();
        return releases.stream().map(FirmwareReleaseDtos.ReleaseResponse::new).collect(Collectors.toList());
    }

    public FirmwareReleaseDtos.ReleaseResponse getRelease(Long id) {
        adminGuard.requireAdmin();
        return new FirmwareReleaseDtos.ReleaseResponse(getReleaseEntity(id));
    }

    @Transactional
    public FirmwareReleaseDtos.ReleaseResponse upload(MultipartFile file, String version, String priority,
                                                      String releaseNotes, String suppliedTargetDeviceType) {
        adminGuard.requireAdmin();
        String normalizedVersion = normalizeVersion(version);
        FirmwareRelease.Priority parsedPriority = parsePriority(priority);
        String target = (suppliedTargetDeviceType == null || suppliedTargetDeviceType.isBlank())
                ? targetDeviceType
                : normalizeTarget(suppliedTargetDeviceType);
        if (!target.equalsIgnoreCase(targetDeviceType)) {
            throw new BadRequestException("Firmware target device type is not supported");
        }
        if (!signer.isConfigured()) {
            throw new BadRequestException("OTA signing key is not configured on the server");
        }
        if (releaseRepository.existsByVersion(normalizedVersion)) {
            throw new ConflictException("Firmware version already exists");
        }
        if (file == null || file.isEmpty()) throw new BadRequestException("Firmware file is required");
        String originalName = file.getOriginalFilename() == null ? "firmware.bin" : file.getOriginalFilename();
        if (!originalName.toLowerCase(Locale.ROOT).endsWith(".bin")) {
            throw new BadRequestException("Firmware file must be a .bin image");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length < 8) throw new BadRequestException("Firmware file is too small");
            if (bytes.length > MAX_FIRMWARE_BYTES) throw new BadRequestException("Firmware file exceeds 1 MB limit");
            if (bytes[0] != (byte) 0xE9 && bytes[0] != (byte) 0xEA) {
                throw new BadRequestException("Firmware file is not an ESP8266 image");
            }
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            String sha256 = toHex(digest);
            String signature = signer.signFirmware(bytes);

            Files.createDirectories(storageDirectory);
            String storedName = normalizedVersion.replace('.', '_') + "-" + Long.toHexString(System.nanoTime()) + ".bin";
            Path destination = storageDirectory.resolve(storedName).normalize();
            if (!destination.startsWith(storageDirectory.normalize())) {
                throw new BadRequestException("Invalid firmware path");
            }
            Files.write(destination, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

            FirmwareRelease release = new FirmwareRelease();
            release.setVersion(normalizedVersion);
            release.setPriority(parsedPriority);
            release.setReleaseNotes(releaseNotes == null ? "" : releaseNotes.trim());
            release.setFirmwarePath(destination.toString());
            release.setFirmwareFilename(originalName);
            release.setFirmwareSize((long) bytes.length);
            release.setSha256(sha256);
            release.setSignature(signature);
            release.setTargetDeviceType(target);
            release.setActive(false);
            return new FirmwareReleaseDtos.ReleaseResponse(releaseRepository.save(release));
        } catch (IOException e) {
            throw new BadRequestException("Could not store firmware file");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    @Transactional
    public void setActive(Long id, boolean active) {
        adminGuard.requireAdmin();
        FirmwareRelease release = getReleaseEntity(id);
        release.setActive(active);
        releaseRepository.save(release);
        if (!active) {
            cancelPendingJobs(release.getId());
            return;
        }

        // Only one release is published at a time. Superseded jobs must not be
        // discoverable by devices after a newer release goes live.
        for (FirmwareRelease other : releaseRepository.findByActiveTrue()) {
            if (other.getId().equals(release.getId())) continue;
            other.setActive(false);
            releaseRepository.save(other);
            cancelPendingJobs(other.getId());
        }
        createJobsForAllDevices(release);
    }

    private void cancelPendingJobs(Long releaseId) {
        List<OtaUpdateJob> pending = jobRepository.findByFirmwareReleaseIdAndStatusIn(releaseId,
                EnumSet.of(OtaUpdateJob.Status.AVAILABLE, OtaUpdateJob.Status.APPROVED,
                        OtaUpdateJob.Status.DOWNLOADING, OtaUpdateJob.Status.INSTALLING));
        for (OtaUpdateJob job : pending) {
            job.setStatus(OtaUpdateJob.Status.CANCELLED);
            job.setCompletedAt(Instant.now());
            job.setDownloadTokenHash(null);
            job.setDownloadTokenExpiresAt(null);
            jobRepository.save(job);
        }
    }

    private void createJobsForAllDevices(FirmwareRelease release) {
        List<Device> devices = deviceRepository.findAll();
        for (Device device : devices) {
            boolean alreadyQueued = jobRepository
                    .findTopByDeviceIdAndFirmwareReleaseIdOrderByRequestedAtDesc(device.getId(), release.getId())
                    .isPresent();
            if (alreadyQueued) continue;
            boolean activeJobExists = jobRepository
                    .findTopByDeviceIdAndStatusInOrderByRequestedAtDesc(device.getId(),
                            EnumSet.of(OtaUpdateJob.Status.AVAILABLE, OtaUpdateJob.Status.APPROVED,
                                    OtaUpdateJob.Status.DOWNLOADING, OtaUpdateJob.Status.INSTALLING))
                    .isPresent();
            if (activeJobExists) continue;
            OtaUpdateJob job = new OtaUpdateJob();
            job.setDeviceId(device.getId());
            job.setFirmwareReleaseId(release.getId());
            job.setStatus(OtaUpdateJob.Status.AVAILABLE);
            job.setRequestedAt(Instant.now());
            jobRepository.save(job);
        }
    }

    private FirmwareRelease getReleaseEntity(Long id) {
        return releaseRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Firmware release not found"));
    }

    public FirmwareRelease getActiveReleaseEntity(Long id) {
        FirmwareRelease release = getReleaseEntity(id);
        if (!release.isActive()) throw new ResourceNotFoundException("Firmware release is not published");
        return release;
    }

    private static String normalizeVersion(String version) {
        if (version == null) throw new BadRequestException("Firmware version is required");
        String v = version.trim();
        if (!SemanticVersion.isValid(v)) throw new BadRequestException("Firmware version must be semantic (e.g. 1.2.0)");
        return v;
    }

    private static FirmwareRelease.Priority parsePriority(String priority) {
        if (priority == null) throw new BadRequestException("Firmware priority is required");
        try {
            return FirmwareRelease.Priority.valueOf(priority.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid firmware priority");
        }
    }

    private static String normalizeTarget(String target) {
        if (target == null || target.isBlank()) throw new BadRequestException("Target device type is required");
        return target.trim().toUpperCase(Locale.ROOT);
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) builder.append(String.format("%02x", b));
        return builder.toString();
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
            String normalizedHost = host.toLowerCase(Locale.ROOT);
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
}
