package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.RelayCommandRequest;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import com.freeutils.homeautomation.tcp.TcpCommandService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class DeviceCommandService {

    private final DeviceRepository deviceRepository;
    private final DeviceConnectionManager connectionManager;
    private final TcpCommandService tcpCommandService;

    public DeviceCommandService(DeviceRepository deviceRepository,
                               DeviceConnectionManager connectionManager,
                               TcpCommandService tcpCommandService) {
        this.deviceRepository = deviceRepository;
        this.connectionManager = connectionManager;
        this.tcpCommandService = tcpCommandService;
    }

    public ResponseEntity<ApiResponse<Map<String, Object>>> sendRelayCommand(Long ownerId, Long deviceId, RelayCommandRequest request) {
        Device device = deviceRepository.findByIdAndOwnerId(deviceId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));

        if (!connectionManager.isDeviceOnline(device.getUniqueId())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.error("Device is offline"));
        }

        TcpCommandService.CommandDispatchResult result = tcpCommandService.sendRelayCommand(
                device.getUniqueId(), request.getRelay(), request.getState());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("deviceId", device.getUniqueId());
        data.put("relay", request.getRelay());
        data.put("requestedState", request.getState());
        data.put("commandId", result.getCommandId());
        data.put("sent", result.isSent());
        data.put("acknowledged", result.isAcknowledged());
        data.put("deviceOnline", result.isDeviceOnline());

        if (!result.isDeviceOnline()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiResponse.error("Device is offline"));
        }
        if (!result.isSent()) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(new ApiResponse<>(false, result.getMessage(), data));
        }
        if (!result.isAcknowledged()) {
            // Command was sent but not confirmed; do not claim relay changed.
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(new ApiResponse<>(false, result.getMessage(), data));
        }

        // ACK received means device accepted command; actual relay status is updated by RELAY_STATUS message.
        return ResponseEntity.ok(new ApiResponse<>(true, "Command sent and acknowledged. Waiting/recording device status update.", data));
    }
}
