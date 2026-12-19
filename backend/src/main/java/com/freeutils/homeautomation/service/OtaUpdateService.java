package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.FirmwareReleaseRepository;
import com.freeutils.homeautomation.security.EspAuthenticationFilter;
import com.freeutils.homeautomation.util.SemanticVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/**
 * Simplified automatic OTA service.
 *
 * Replaces the old approval/job/token architecture. A single check compares the
 * firmware version reported by the ESP against the latest active published
 * release. When an update is available the firmware binary is served directly
 * (no download token, no approval, no per-device job).
 *
 * The only persisted device mutation is {@code hae_devices.d_firmware_version},
 * updated from the version the ESP actually reports (never from a binary the
 * backend merely sent).
 */
@Service
public class OtaUpdateService {

    private static final Logger log = LoggerFactory.getLogger(OtaUpdateService.class);
    private static final String OTA_TARGET_DEVICE_TYPE = "ESP8266";

    private final FirmwareReleaseRepository releaseRepository;
    private final DeviceRepository deviceRepository;
    private final PasswordEncoder passwordEncoder;

    public OtaUpdateService(FirmwareReleaseRepository releaseRepository,
                            DeviceRepository deviceRepository,
                            PasswordEncoder passwordEncoder) {
        this.releaseRepository = releaseRepository;
        this.deviceRepository = deviceRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /** Firmware binary + verification metadata returned to the ESP when an update is available. */
    public record BinaryRelease(String version, String filename, long size, String sha256,
                                String signature, String targetDeviceType, Path path) {}

    /** Result of a version/OTA check. */
    public record OtaCheckResult(boolean updateAvailable, String currentVersion, String latestVersion,
                                 BinaryRelease release) {}

    /**
     * Handle an ESP OTA check request, which also doubles as version reporting.
     *
     * 1. Authenticates the ESP device via its permanent device key.
     * 2. Validates the reported firmware version.
     * 3. Persists the reported version in {@code d_firmware_version} only when it changed.
     * 4. Finds the latest active/published ESP8266 release.
     * 5. Compares using semantic versioning; equal/newer installed => no update, no downgrade.
     */
    @Transactional
    public OtaCheckResult checkForUpdate(String deviceId, String reportedVersion) {
        Device device = requireEspDevice(deviceId);

        if (reportedVersion == null || !SemanticVersion.isValid(reportedVersion.trim())) {
            throw new BadRequestException("Invalid firmware version");
        }
        String installedVersion = reportedVersion.trim();

        // Persist the version actually reported by the ESP (authoritative after boot/install).
        if (!installedVersion.equals(device.getFirmwareVersion())) {
            device.setFirmwareVersion(installedVersion);
            deviceRepository.save(device);
        } else {
            log.debug("OTA check: device {} firmware unchanged ({})", deviceId, installedVersion);
        }

        FirmwareRelease latest = findLatestActiveCompatibleRelease().orElse(null);
        if (latest == null) {
            return new OtaCheckResult(false, installedVersion, null, null);
        }
        if (!SemanticVersion.isValid(latest.getVersion())) {
            log.warn("Latest active firmware release {} has invalid version '{}'",
                    latest.getId(), latest.getVersion());
            return new OtaCheckResult(false, installedVersion, null, null);
        }

        int cmp = SemanticVersion.compare(installedVersion, latest.getVersion());
        if (cmp >= 0) {
            // Equal or newer installed version: no update / no downgrade.
            return new OtaCheckResult(false, installedVersion, latest.getVersion(), null);
        }

        Path path = Path.of(latest.getFirmwarePath());
        return new OtaCheckResult(true, installedVersion, latest.getVersion(),
                new BinaryRelease(latest.getVersion(), latest.getFirmwareFilename(),
                        latest.getFirmwareSize() == null ? 0L : latest.getFirmwareSize(),
                        latest.getSha256(), latest.getSignature(), latest.getTargetDeviceType(), path));
    }

    private java.util.Optional<FirmwareRelease> findLatestActiveCompatibleRelease() {
        List<FirmwareRelease> releases = releaseRepository.findByActiveTrue();
        return releases.stream()
                .filter(r -> r.getVersion() != null && SemanticVersion.isValid(r.getVersion()))
                .filter(r -> OTA_TARGET_DEVICE_TYPE.equalsIgnoreCase(r.getTargetDeviceType()))
                .max(Comparator.comparing(FirmwareRelease::getVersion, SemanticVersion::compare));
    }

    private Device requireEspDevice(String deviceId) {
        Device device = deviceRepository.findByUniqueId(deviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not registered"));
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean deviceAuth = hasAuthority(auth, EspAuthenticationFilter.ROLE_ESP_DEVICE);
        if (!deviceAuth) {
            throw new com.freeutils.homeautomation.exception.UnauthorizedEspException(
                    "Missing ESP device credentials");
        }
        String provided = auth.getCredentials() == null ? "" : auth.getCredentials().toString();
        String hash = device.getDeviceKeyHash();
        if (hash == null || hash.isBlank() || !passwordEncoder.matches(provided, hash)) {
            throw new com.freeutils.homeautomation.exception.UnauthorizedEspException("Invalid device key");
        }
        return device;
    }

    private boolean hasAuthority(Authentication authentication, String authority) {
        return authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream().anyMatch(a -> authority.equals(a.getAuthority()));
    }
}
