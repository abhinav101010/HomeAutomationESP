package com.freeutils.homeautomation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Short-lived session token for ESP8266 devices.
 *
 * Allows normal device communication (config polling, relay state sync) over
 * plain HTTP without transmitting permanent device keys or the bootstrap secret.
 *
 * Tokens are issued over HTTPS via POST /api/esp/ota/{deviceId}/session-token
 * after successful ESP header authentication. They are bound to a device ID and
 * expire after a configurable TTL.
 */
@Entity
@Table(name = "hae_esp_session_tokens")
public class EspSessionToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "est_id")
    private Long id;

    @Column(name = "est_token", nullable = false, unique = true, length = 64)
    private String token;

    @Column(name = "est_device_id", nullable = false)
    private String deviceId;

    @Column(name = "est_expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "est_created_at", nullable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
