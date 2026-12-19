package com.freeutils.homeautomation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "hae_devices")
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "d_id")
    private Long id;

    @Column(name = "d_name", nullable = false)
    private String name;

    @Column(name = "d_unique_id", nullable = false, unique = true)
    private String uniqueId;

    @Column(name = "d_ssid", nullable = false)
    private String ssid;

    @Column(name = "d_pass", nullable = false)
    private String wifiPassword;

    @Column(name = "d_owner", nullable = false)
    private Long ownerId;

    @Column(name = "d_status", nullable = false, length = 4)
    private String status;

    /** BCrypt hash of the ESP device key; raw key is never stored. Null until bootstrapped. */
    @Column(name = "d_device_key_hash", length = 100)
    private String deviceKeyHash;

    /** BCrypt hash of the dedicated HTTP device key; raw key is never stored.
     *  Used only for normal configuration polling over plain HTTP. */
    @Column(name = "d_http_device_key_hash", length = 100)
    private String httpDeviceKeyHash;

    /** Installed firmware version reported by the ESP (semver). Null/unknown for legacy devices. */
    @Column(name = "d_firmware_version", length = 20)
    private String firmwareVersion;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getUniqueId() { return uniqueId; }
    public void setUniqueId(String uniqueId) { this.uniqueId = uniqueId; }
    public String getSsid() { return ssid; }
    public void setSsid(String ssid) { this.ssid = ssid; }
    public String getWifiPassword() { return wifiPassword; }
    public void setWifiPassword(String wifiPassword) { this.wifiPassword = wifiPassword; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDeviceKeyHash() { return deviceKeyHash; }
    public void setDeviceKeyHash(String deviceKeyHash) { this.deviceKeyHash = deviceKeyHash; }
    public String getHttpDeviceKeyHash() { return httpDeviceKeyHash; }
    public void setHttpDeviceKeyHash(String httpDeviceKeyHash) { this.httpDeviceKeyHash = httpDeviceKeyHash; }
    public String getFirmwareVersion() { return firmwareVersion; }
    public void setFirmwareVersion(String firmwareVersion) { this.firmwareVersion = firmwareVersion; }
}
