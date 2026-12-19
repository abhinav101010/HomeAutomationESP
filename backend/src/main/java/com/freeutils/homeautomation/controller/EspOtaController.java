package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.OtaDtos;
import com.freeutils.homeautomation.service.OtaUpdateService;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * ESP OTA endpoint (permanent device-key authenticated).
 *
 * A single endpoint handles both version reporting and update checking:
 *   POST /api/esp/ota/{deviceId}/check  body: {"installedVersion": "..."}
 *
 * Response A (up to date): JSON with updateAvailable=false.
 * Response B (update available): the firmware BIN as the HTTP body with
 * X-OTA-* verification headers and Content-Type: application/octet-stream.
 */
@RestController
@RequestMapping("/api/esp/ota")
public class EspOtaController {

    private final OtaUpdateService otaUpdateService;

    public EspOtaController(OtaUpdateService otaUpdateService) {
        this.otaUpdateService = otaUpdateService;
    }

    @PostMapping("/{deviceId}/check")
    @PreAuthorize("hasAuthority('ROLE_ESP_DEVICE')")
    public ResponseEntity<?> check(@PathVariable String deviceId,
                                   @Valid @RequestBody OtaDtos.EspOtaCheckRequest request) {
        OtaUpdateService.OtaCheckResult result = otaUpdateService.checkForUpdate(
                deviceId, request.getInstalledVersion());

        if (!result.updateAvailable()) {
            OtaDtos.EspOtaCheckResponse body = new OtaDtos.EspOtaCheckResponse(
                    false, result.currentVersion(), result.latestVersion());
            return ResponseEntity.ok(ApiResponse.ok("Device is up to date", body));
        }

        OtaUpdateService.BinaryRelease release = result.release();
        Resource resource = new org.springframework.core.io.FileSystemResource(release.path());
        if (!resource.exists() || !resource.isReadable()) {
            return ResponseEntity.status(503)
                    .body(ApiResponse.error("Firmware binary is not available on the server"));
        }

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + release.filename() + "\"")
                .header("X-OTA-Update-Available", "true")
                .header("X-OTA-Version", release.version())
                .header("X-OTA-Filename", release.filename())
                .header("X-OTA-Size", String.valueOf(release.size()))
                .header("X-OTA-SHA256", release.sha256())
                .header("X-OTA-Signature", release.signature())
                .header("X-OTA-Target-Device-Type", release.targetDeviceType())
                .contentLength(release.size())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(resource);
    }
}
