package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.RelayCommandRequest;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import com.freeutils.homeautomation.tcp.TcpCommandService;
import com.freeutils.homeautomation.tcp.TcpProtocol;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> sendRelayCommand(Long ownerId, Long deviceId, RelayCommandRequest request) {
        Device device = deviceRepository.findByIdAndOwnerIdForUpdate(deviceId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));

        String currentStatus = device.getStatus();
        if (!TcpProtocol.isValidRelayStatus(currentStatus)) {
            throw new BadRequestException("Device has invalid relay status");
        }
        if (!TcpProtocol.isValidRelayIndex(request.getRelay()) || !TcpProtocol.isValidRelayState(request.getState())) {
            throw new BadRequestException("Invalid relay command");
        }

        // Persist desired state first (authoritative DB state) regardless of TCP connectivity.
        // PESSIMISTIC_WRITE lock above serializes concurrent toggles for this device row.
        String desiredStatus = applyRelayState(currentStatus, request.getRelay(), request.getState());
        boolean statusChanged = !desiredStatus.equals(currentStatus);
        if (statusChanged) {
            device.setStatus(desiredStatus);
            deviceRepository.saveAndFlush(device);
        }

        String deviceUniqueId = device.getUniqueId();
        boolean deviceOnline = connectionManager.isDeviceOnline(deviceUniqueId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("deviceId", deviceUniqueId);
        data.put("relay", request.getRelay());
        data.put("requestedState", request.getState());
        data.put("status", desiredStatus);
        data.put("statusChanged", statusChanged);
        data.put("deviceOnline", deviceOnline);

        if (!deviceOnline) {
            data.put("queued", true);
            data.put("sent", false);
            data.put("acknowledged", false);
            data.put("commandId", null);
            return ResponseEntity.ok(new ApiResponse<>(true,
                    "Relay status saved. Device is offline; it will sync on reconnect.", data));
        }

        TcpCommandService.CommandDispatchResult result = tcpCommandService.sendRelayCommand(
                deviceUniqueId, request.getRelay(), request.getState());

        data.put("queued", false);
        data.put("commandId", result.getCommandId());
        data.put("sent", result.isSent());
        data.put("acknowledged", result.isAcknowledged());
        data.put("deviceOnline", result.isDeviceOnline());

        if (!result.isDeviceOnline()) {
            // Race: device disconnected after DB write/online check. Desired state is already persisted.
            data.put("queued", true);
            data.put("sent", false);
            data.put("acknowledged", false);
            data.put("deviceOnline", false);
            return ResponseEntity.ok(new ApiResponse<>(true,
                    "Relay status saved. Device went offline before command delivery; it will sync on reconnect.", data));
        }
        if (!result.isSent()) {
            // DB already has desired state; report delivery failure without claiming live change.
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(new ApiResponse<>(false, result.getMessage(), data));
        }
        if (!result.isAcknowledged()) {
            // Command was sent but not confirmed; do not claim relay changed.
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(new ApiResponse<>(false, result.getMessage(), data));
        }

        // ACK received means device accepted command; actual relay status may also be updated by RELAY_STATUS message.
        return ResponseEntity.ok(new ApiResponse<>(true,
                "Command sent and acknowledged. Waiting/recording device status update.", data));
    }

    private static String applyRelayState(String currentStatus, int relay, String state) {
        char[] chars = currentStatus.toCharArray();
        chars[relay - 1] = "ON".equals(state) ? '1' : '0';
        return new String(chars);
    }
}
