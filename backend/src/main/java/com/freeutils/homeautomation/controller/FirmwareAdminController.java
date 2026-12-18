package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.FirmwareReleaseDtos;
import com.freeutils.homeautomation.service.FirmwareReleaseService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/** Administrator-only firmware release management. Uses normal JWT plus configured admin allow-list. */
@RestController
@RequestMapping("/api/admin/firmware")
public class FirmwareAdminController {

    private final FirmwareReleaseService firmwareReleaseService;

    public FirmwareAdminController(FirmwareReleaseService firmwareReleaseService) {
        this.firmwareReleaseService = firmwareReleaseService;
    }

    @GetMapping("/releases")
    public ResponseEntity<ApiResponse<List<FirmwareReleaseDtos.ReleaseResponse>>> listReleases(
            @RequestParam(defaultValue = "false") boolean activeOnly) {
        return ResponseEntity.ok(ApiResponse.ok("Firmware releases fetched", firmwareReleaseService.listReleases(activeOnly)));
    }

    @GetMapping("/releases/{id}")
    public ResponseEntity<ApiResponse<FirmwareReleaseDtos.ReleaseResponse>> getRelease(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Firmware release fetched", firmwareReleaseService.getRelease(id)));
    }

    @PostMapping(value = "/releases", consumes = "multipart/form-data")
    public ResponseEntity<ApiResponse<FirmwareReleaseDtos.ReleaseResponse>> upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam("version") String version,
            @RequestParam("priority") String priority,
            @RequestParam(value = "releaseNotes", required = false) String releaseNotes,
            @RequestParam(value = "targetDeviceType", required = false) String targetDeviceType) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok("Firmware uploaded",
                firmwareReleaseService.upload(file, version, priority, releaseNotes, targetDeviceType)));
    }

    @PostMapping("/releases/{id}/publish")
    public ResponseEntity<ApiResponse<Void>> publish(@PathVariable Long id) {
        firmwareReleaseService.setActive(id, true);
        return ResponseEntity.ok(ApiResponse.ok("Firmware release published", null));
    }

    @PostMapping("/releases/{id}/deactivate")
    public ResponseEntity<ApiResponse<Void>> deactivate(@PathVariable Long id) {
        firmwareReleaseService.setActive(id, false);
        return ResponseEntity.ok(ApiResponse.ok("Firmware release deactivated", null));
    }
}
