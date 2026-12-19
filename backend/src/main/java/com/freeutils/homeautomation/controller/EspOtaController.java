package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.OtaDtos;
import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.service.OtaUpdateService;
import jakarta.validation.Valid;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** OTA endpoints for ESP8266 devices, authenticated by ESP header keys. */
@RestController
@RequestMapping("/api/esp/ota")
public class EspOtaController {

    private final OtaUpdateService otaUpdateService;

    public EspOtaController(OtaUpdateService otaUpdateService) {
        this.otaUpdateService = otaUpdateService;
    }

    @GetMapping("/{deviceId}/check")
    @PreAuthorize("hasAnyAuthority('ROLE_ESP_BOOTSTRAP','ROLE_ESP_DEVICE')")
    public ResponseEntity<ApiResponse<OtaDtos.EspOtaCheckResponse>> check(@PathVariable String deviceId) {
        return ResponseEntity.ok(ApiResponse.ok("OTA check complete", otaUpdateService.espCheck(deviceId)));
    }

    @PostMapping("/{deviceId}/status")
    @PreAuthorize("hasAnyAuthority('ROLE_ESP_BOOTSTRAP','ROLE_ESP_DEVICE')")
    public ResponseEntity<ApiResponse<Void>> report(@PathVariable String deviceId,
                                                    @Valid @RequestBody OtaDtos.EspOtaStatusReport report) {
        otaUpdateService.espReport(deviceId, report);
        return ResponseEntity.ok(ApiResponse.ok("OTA status reported", null));
    }

    @PostMapping("/{deviceId}/version")
    @PreAuthorize("hasAnyAuthority('ROLE_ESP_BOOTSTRAP','ROLE_ESP_DEVICE')")
    public ResponseEntity<ApiResponse<OtaDtos.EspVersionReportResponse>> reportVersion(@PathVariable String deviceId,
                                                           @RequestBody OtaDtos.EspVersionReport report) {
        OtaDtos.EspVersionReportResponse response = otaUpdateService.reportVersion(deviceId, report.getInstalledVersion());
        return ResponseEntity.ok(ApiResponse.ok("Firmware version reported", response));
    }

    @GetMapping("/{deviceId}/download/{jobId}")
    @PreAuthorize("hasAnyAuthority('ROLE_ESP_BOOTSTRAP','ROLE_ESP_DEVICE')")
    public ResponseEntity<Resource> download(@PathVariable String deviceId, @PathVariable Long jobId,
                                             @RequestParam("token") String token) {
        FirmwareRelease release = otaUpdateService.authorizeDownload(deviceId, jobId, token);
        Resource resource = new FileSystemResource(release.getFirmwarePath());
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + release.getFirmwareFilename() + "\"")
                .contentLength(release.getFirmwareSize())
                .body(resource);
    }
}
