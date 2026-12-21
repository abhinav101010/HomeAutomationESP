package com.freeutils.homeautomation.tcp;

import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.repository.DeviceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class TcpAuthenticationService {
    private static final Logger log = LoggerFactory.getLogger(TcpAuthenticationService.class);

    private final DeviceRepository deviceRepository;
    private final PasswordEncoder passwordEncoder;

    public TcpAuthenticationService(DeviceRepository deviceRepository, PasswordEncoder passwordEncoder) {
        this.deviceRepository = deviceRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Validates permanent device key against stored BCrypt hash. Raw key is never logged/stored.
     */
    public boolean authenticate(String deviceId, String rawDeviceKey) {
        if (deviceId == null || deviceId.isBlank() || rawDeviceKey == null || rawDeviceKey.isBlank()) {
            return false;
        }
        Device device = deviceRepository.findByUniqueId(deviceId).orElse(null);
        if (device == null) {
            log.warn("TCP auth failed: unknown deviceId={}", deviceId);
            return false;
        }
        String hash = device.getDeviceKeyHash();
        if (hash == null || hash.isBlank()) {
            log.warn("TCP auth failed: no device key hash deviceId={}", deviceId);
            return false;
        }
        boolean ok = passwordEncoder.matches(rawDeviceKey, hash);
        if (!ok) {
            log.warn("TCP auth failed: invalid key deviceId={}", deviceId);
        }
        return ok;
    }
}
