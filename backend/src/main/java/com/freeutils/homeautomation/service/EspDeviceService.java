package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.EspConfigResponse;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.exception.UnauthorizedEspException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;

@Service
public class EspDeviceService {

    private final DeviceRepository deviceRepository;
    private final PasswordEncoder passwordEncoder;

    public EspDeviceService(DeviceRepository deviceRepository, PasswordEncoder passwordEncoder) {
        this.deviceRepository = deviceRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public ResponseEntity<ApiResponse<EspConfigResponse>> getConfig(String deviceId) {
        // Device existence/identity check. Unknown device -> 404.
        Device device = deviceRepository.findByUniqueId(deviceId)
                .orElseThrow(() -> new com.freeutils.homeautomation.exception.ResourceNotFoundException("Device not registered"));

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean bootstrap = hasAuthority(auth, "ROLE_ESP_BOOTSTRAP");
        boolean deviceAuth = hasAuthority(auth, "ROLE_ESP_DEVICE");
        boolean httpDeviceAuth = hasAuthority(auth, "ROLE_ESP_HTTP_DEVICE");

        String rawKeyToReturn = null;

        if (bootstrap) {
            // Bootstrap rotates the key every time it is used; prior key is invalidated.
            String newKey = generateSecureDeviceKey();
            // Only hash is stored; raw key returned exactly once.
            device.setDeviceKeyHash(passwordEncoder.encode(newKey));
            deviceRepository.save(device);
            rawKeyToReturn = newKey;
        } else if (deviceAuth) {
            String provided = auth.getCredentials() == null ? "" : auth.getCredentials().toString();
            String hash = device.getDeviceKeyHash();
            if (hash == null || hash.isBlank() || !passwordEncoder.matches(provided, hash)) {
                throw new UnauthorizedEspException("Invalid device key");
            }
        } else if (httpDeviceAuth) {
            // Dedicated HTTP device key: validate against stored HTTP device key hash.
            // Do not rotate or return a new key; this key is only for config polling.
            String provided = auth.getCredentials() == null ? "" : auth.getCredentials().toString();
            String hash = device.getHttpDeviceKeyHash();
            if (hash == null || hash.isBlank() || !passwordEncoder.matches(provided, hash)) {
                throw new UnauthorizedEspException("Invalid HTTP device key");
            }
        } else {
            // Should be prevented by filter, but fail closed.
            throw new UnauthorizedEspException("Missing ESP credentials");
        }

        EspConfigResponse payload = new EspConfigResponse(
                device.getUniqueId(),
                device.getSsid(),
                device.getWifiPassword(),
                device.getStatus(),
                rawKeyToReturn,
                bootstrap ? generateHttpDeviceKey(device) : null,
                device.getFirmwareVersion()
        );
        return ResponseEntity.ok(ApiResponse.ok("Configuration fetched successfully", payload));
    }

    private boolean hasAuthority(Authentication authentication, String authority) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> authority.equals(a.getAuthority()));
    }

    private String generateSecureDeviceKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Generates and stores a dedicated HTTP device key for the given device.
     * Returns the raw key (to be sent to the ESP once) and stores only the BCrypt hash.
     */
    private String generateHttpDeviceKey(Device device) {
        String newKey = generateSecureDeviceKey();
        device.setHttpDeviceKeyHash(passwordEncoder.encode(newKey));
        deviceRepository.save(device);
        return newKey;
    }
}
