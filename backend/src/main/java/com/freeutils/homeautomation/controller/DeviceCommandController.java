package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.RelayCommandRequest;
import com.freeutils.homeautomation.security.UserPrincipal;
import com.freeutils.homeautomation.service.DeviceCommandService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/devices")
public class DeviceCommandController {

    private final DeviceCommandService deviceCommandService;

    public DeviceCommandController(DeviceCommandService deviceCommandService) {
        this.deviceCommandService = deviceCommandService;
    }

    @PostMapping("/{id}/relays")
    public ResponseEntity<ApiResponse<Map<String, Object>>> sendRelayCommand(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody RelayCommandRequest request) {
        return deviceCommandService.sendRelayCommand(principal.getId(), id, request);
    }
}
