package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.OtaDtos;
import com.freeutils.homeautomation.service.OtaUpdateService;
import com.freeutils.homeautomation.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Owner-facing OTA APIs using the existing JWT authentication. */
@RestController
@RequestMapping("/api/ota")
public class OtaController {

    private final OtaUpdateService otaUpdateService;

    public OtaController(OtaUpdateService otaUpdateService) {
        this.otaUpdateService = otaUpdateService;
    }

    @GetMapping("/updates")
    public ResponseEntity<ApiResponse<List<OtaDtos.DeviceOtaStatusResponse>>> getUserUpdates(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok("OTA updates fetched", otaUpdateService.getUserUpdates(principal.getId())));
    }

    @GetMapping("/devices/{deviceDbId}")
    public ResponseEntity<ApiResponse<OtaDtos.DeviceOtaStatusResponse>> getUserUpdate(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long deviceDbId) {
        return ResponseEntity.ok(ApiResponse.ok("OTA update fetched", otaUpdateService.getUserUpdate(principal.getId(), deviceDbId)));
    }

    @PostMapping("/devices/{deviceDbId}/updates/{jobId}/approve")
    public ResponseEntity<ApiResponse<OtaDtos.JobActionResponse>> approve(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long deviceDbId, @PathVariable Long jobId) {
        return ResponseEntity.ok(ApiResponse.ok("Update approved", otaUpdateService.approve(principal.getId(), deviceDbId, jobId)));
    }

    @PostMapping("/devices/{deviceDbId}/updates/{jobId}/postpone")
    public ResponseEntity<ApiResponse<OtaDtos.JobActionResponse>> postpone(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long deviceDbId, @PathVariable Long jobId) {
        return ResponseEntity.ok(ApiResponse.ok("Update postponed", otaUpdateService.postpone(principal.getId(), deviceDbId, jobId)));
    }

    @PostMapping("/devices/{deviceDbId}/updates/{jobId}/cancel")
    public ResponseEntity<ApiResponse<OtaDtos.JobActionResponse>> cancel(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long deviceDbId, @PathVariable Long jobId) {
        return ResponseEntity.ok(ApiResponse.ok("Update cancelled", otaUpdateService.cancel(principal.getId(), deviceDbId, jobId)));
    }
}
