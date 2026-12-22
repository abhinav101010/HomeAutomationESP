package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.DeviceDetailResponse;
import com.freeutils.homeautomation.dto.DeviceRequest;
import com.freeutils.homeautomation.dto.DeviceResponse;
import com.freeutils.homeautomation.dto.DeviceStatusRequest;
import com.freeutils.homeautomation.dto.DeviceUpdateRequest;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.User;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ConflictException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.UserRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final UserRepository userRepository;
    private final DeviceConnectionManager connectionManager;

    public DeviceService(DeviceRepository deviceRepository, UserRepository userRepository,
                         DeviceConnectionManager connectionManager) {
        this.deviceRepository = deviceRepository;
        this.userRepository = userRepository;
        this.connectionManager = connectionManager;
    }

    @Transactional
    public DeviceResponse addDevice(Long ownerId, DeviceRequest request) {
        String uniqueId = request.getUniqueId().trim();
        if (deviceRepository.existsByUniqueId(uniqueId)) {
            throw new ConflictException("Device ID already exists");
        }

        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Device device = new Device();
        device.setName(request.getName().trim());
        device.setUniqueId(uniqueId);
        device.setSsid(request.getSsid().trim());
        device.setWifiPassword(request.getPassword());
        device.setOwnerId(ownerId);
        device.setStatus("0000");
        Device saved = deviceRepository.save(device);

        owner.setDevices(appendDeviceId(owner.getDevices(), saved.getId()));
        userRepository.save(owner);

        return toResponse(saved);
    }

    public List<DeviceResponse> getDevices(Long ownerId) {
        return deviceRepository.findByOwnerIdOrderByIdDesc(ownerId)
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    public DeviceDetailResponse getDevice(Long ownerId, Long deviceId) {
        Device device = deviceRepository.findByIdAndOwnerId(deviceId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        return new DeviceDetailResponse(device.getId(), device.getName(), device.getUniqueId(),
                device.getSsid(), device.getWifiPassword(), device.getStatus(),
                connectionManager.isDeviceOnline(device.getUniqueId()));
    }

    @Transactional
    public DeviceResponse updateDevice(Long ownerId, Long deviceId, DeviceUpdateRequest request) {
        Device device = deviceRepository.findByIdAndOwnerId(deviceId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));

        String uniqueId = request.getUniqueId().trim();
        deviceRepository.findByUniqueId(uniqueId).ifPresent(existing -> {
            if (!existing.getId().equals(device.getId())) {
                throw new ConflictException("Device ID already exists");
            }
        });

        device.setName(request.getName().trim());
        device.setUniqueId(uniqueId);
        device.setSsid(request.getSsid().trim());
        device.setWifiPassword(request.getPassword());
        // Ownership and primary key are never changed by this operation.
        Device saved = deviceRepository.save(device);
        return toResponse(saved);
    }

    @Transactional
    public void deleteDevice(Long ownerId, Long deviceId) {
        Device device = deviceRepository.findByIdAndOwnerId(deviceId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        // Invalidate any ESP device key before deleting the device.
        device.setDeviceKeyHash(null);
        deviceRepository.save(device);
        deviceRepository.delete(device);

        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        owner.setDevices(removeDeviceId(owner.getDevices(), deviceId));
        userRepository.save(owner);
    }

    @Transactional
    public DeviceResponse updateStatus(Long ownerId, Long deviceId, DeviceStatusRequest request) {
        Device device = deviceRepository.findByIdAndOwnerId(deviceId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Device not found"));
        device.setStatus(request.getStatus());
        Device saved = deviceRepository.save(device);
        return toResponse(saved);
    }

    private DeviceResponse toResponse(Device device) {
        // Wi-Fi password is included only in authenticated owner-scoped responses.
        // "online" is computed live from the TCP connection manager (not persisted).
        return new DeviceResponse(device.getId(), device.getName(), device.getUniqueId(), device.getSsid(),
                device.getWifiPassword(), device.getStatus(),
                connectionManager.isDeviceOnline(device.getUniqueId()));
    }

    private String appendDeviceId(String devices, Long deviceId) {
        if (devices == null || devices.isBlank()) {
            return String.valueOf(deviceId);
        }
        // Keep ownership authoritative in hae_devices.d_owner; u_devices is maintained for the requested schema.
        List<String> ids = Arrays.stream(devices.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        String idStr = String.valueOf(deviceId);
        if (!ids.contains(idStr)) {
            ids.add(idStr);
        }
        return String.join(",", ids);
    }

    private String removeDeviceId(String devices, Long deviceId) {
        if (devices == null || devices.isBlank()) {
            return "";
        }
        String idStr = String.valueOf(deviceId);
        return Arrays.stream(devices.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && !s.equals(idStr))
                .collect(Collectors.joining(","));
    }
}
