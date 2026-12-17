package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.DeviceDetailResponse;
import com.freeutils.homeautomation.dto.DeviceRequest;
import com.freeutils.homeautomation.dto.DeviceResponse;
import com.freeutils.homeautomation.dto.DeviceStatusRequest;
import com.freeutils.homeautomation.dto.DeviceUpdateRequest;
import com.freeutils.homeautomation.security.UserPrincipal;
import com.freeutils.homeautomation.service.DeviceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    private final DeviceService deviceService;

    public DeviceController(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<DeviceResponse>> addDevice(@AuthenticationPrincipal UserPrincipal principal,
                                                                  @Valid @RequestBody DeviceRequest request) {
        DeviceResponse device = deviceService.addDevice(principal.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Device added successfully", device));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<DeviceResponse>>> getDevices(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok("Devices fetched successfully", deviceService.getDevices(principal.getId())));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<DeviceDetailResponse>> getDevice(@AuthenticationPrincipal UserPrincipal principal,
                                                                       @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Device fetched successfully", deviceService.getDevice(principal.getId(), id)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<DeviceResponse>> updateDevice(@AuthenticationPrincipal UserPrincipal principal,
                                                                    @PathVariable Long id,
                                                                    @Valid @RequestBody DeviceUpdateRequest request) {
        DeviceResponse device = deviceService.updateDevice(principal.getId(), id, request);
        return ResponseEntity.ok(ApiResponse.ok("Device updated successfully", device));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteDevice(@AuthenticationPrincipal UserPrincipal principal,
                                                          @PathVariable Long id) {
        deviceService.deleteDevice(principal.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Device deleted successfully", null));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<ApiResponse<DeviceResponse>> updateStatus(@AuthenticationPrincipal UserPrincipal principal,
                                                                    @PathVariable Long id,
                                                                    @Valid @RequestBody DeviceStatusRequest request) {
        DeviceResponse device = deviceService.updateStatus(principal.getId(), id, request);
        return ResponseEntity.ok(ApiResponse.ok("Device status updated", device));
    }
}
