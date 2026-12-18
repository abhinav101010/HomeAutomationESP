package com.freeutils.homeautomation.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "firmware_releases", indexes = {
        @Index(name = "idx_firmware_release_version", columnList = "version", unique = true),
        @Index(name = "idx_firmware_release_active", columnList = "is_active")
})
public class FirmwareRelease {

    public enum Priority { CRITICAL, RECOMMENDED, OPTIONAL }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Priority priority;

    @Column(name = "release_notes", length = 4000)
    private String releaseNotes;

    @Column(name = "firmware_path", nullable = false, length = 512)
    private String firmwarePath;

    @Column(name = "firmware_filename", nullable = false, length = 255)
    private String firmwareFilename;

    @Column(name = "firmware_size", nullable = false)
    private Long firmwareSize;

    @Column(name = "sha256", nullable = false, length = 64)
    private String sha256;

    @Column(name = "signature", nullable = false, length = 512)
    private String signature; // Base64 signature of SHA-256 digest

    @Column(name = "target_device_type", nullable = false, length = 64)
    private String targetDeviceType;

    @Column(name = "is_active", nullable = false)
    private boolean active = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    public void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public Priority getPriority() { return priority; }
    public void setPriority(Priority priority) { this.priority = priority; }
    public String getReleaseNotes() { return releaseNotes; }
    public void setReleaseNotes(String releaseNotes) { this.releaseNotes = releaseNotes; }
    public String getFirmwarePath() { return firmwarePath; }
    public void setFirmwarePath(String firmwarePath) { this.firmwarePath = firmwarePath; }
    public String getFirmwareFilename() { return firmwareFilename; }
    public void setFirmwareFilename(String firmwareFilename) { this.firmwareFilename = firmwareFilename; }
    public Long getFirmwareSize() { return firmwareSize; }
    public void setFirmwareSize(Long firmwareSize) { this.firmwareSize = firmwareSize; }
    public String getSha256() { return sha256; }
    public void setSha256(String sha256) { this.sha256 = sha256; }
    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }
    public String getTargetDeviceType() { return targetDeviceType; }
    public void setTargetDeviceType(String targetDeviceType) { this.targetDeviceType = targetDeviceType; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
