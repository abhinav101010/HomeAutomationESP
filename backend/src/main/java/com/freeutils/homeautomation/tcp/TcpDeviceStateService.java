package com.freeutils.homeautomation.tcp;

import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.repository.DeviceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TcpDeviceStateService {
    private static final Logger log = LoggerFactory.getLogger(TcpDeviceStateService.class);

    private final DeviceRepository deviceRepository;

    public TcpDeviceStateService(DeviceRepository deviceRepository) {
        this.deviceRepository = deviceRepository;
    }

    @Transactional
    public boolean updateRelayStatus(String deviceId, String relayStatus) {
        if (deviceId == null || !TcpProtocol.isValidRelayStatus(relayStatus)) {
            return false;
        }
        Device device = deviceRepository.findByUniqueId(deviceId).orElse(null);
        if (device == null) {
            log.warn("TCP status update for unknown deviceId={}", deviceId);
            return false;
        }
        if (!relayStatus.equals(device.getStatus())) {
            device.setStatus(relayStatus);
            deviceRepository.save(device);
            log.info("TCP relay status updated deviceId={} status={}", deviceId, relayStatus);
        }
        return true;
    }

    @Transactional(readOnly = true)
    public String getRelayStatus(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return null;
        }
        Device device = deviceRepository.findByUniqueId(deviceId).orElse(null);
        if (device == null) {
            return null;
        }
        String status = device.getStatus();
        return TcpProtocol.isValidRelayStatus(status) ? status : null;
    }
}
