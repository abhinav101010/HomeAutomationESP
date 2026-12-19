package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.EspConfigResponse;
import com.freeutils.homeautomation.service.EspDeviceService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** ESP-facing endpoints. Authenticated via ESP header keys, never user JWT. */
@RestController
@RequestMapping("/api/esp")
public class EspController {

    private final EspDeviceService espDeviceService;

    public EspController(EspDeviceService espDeviceService) {
        this.espDeviceService = espDeviceService;
    }

    @GetMapping("/config/{deviceId}")
    @PreAuthorize("hasAnyAuthority('ROLE_ESP_BOOTSTRAP','ROLE_ESP_DEVICE','ROLE_ESP_HTTP_DEVICE')")
    public ResponseEntity<ApiResponse<EspConfigResponse>> getConfig(@PathVariable String deviceId) {
        return espDeviceService.getConfig(deviceId);
    }
}
