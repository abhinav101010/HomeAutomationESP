package com.freeutils.homeautomation.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "ota_update_jobs", indexes = {
        @Index(name = "idx_ota_job_device", columnList = "device_id"),
        @Index(name = "idx_ota_job_release", columnList = "firmware_release_id"),
        @Index(name = "idx_ota_job_status", columnList = "status")
})
public class OtaUpdateJob {

    public enum Status {
        AVAILABLE, APPROVED, DOWNLOADING, INSTALLING, SUCCESS, FAILED, CANCELLED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_id", nullable = false)
    private Long deviceId;

    @Column(name = "firmware_release_id", nullable = false)
    private Long firmwareReleaseId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", length = 1000)
    private String failureReason;

    @Column(name = "download_token_hash", length = 100)
    private String downloadTokenHash;

    @Column(name = "download_token_expires_at")
    private Instant downloadTokenExpiresAt;

    @PrePersist
    public void prePersist() {
        if (requestedAt == null) requestedAt = Instant.now();
        if (status == null) status = Status.AVAILABLE;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDeviceId() { return deviceId; }
    public void setDeviceId(Long deviceId) { this.deviceId = deviceId; }
    public Long getFirmwareReleaseId() { return firmwareReleaseId; }
    public void setFirmwareReleaseId(Long firmwareReleaseId) { this.firmwareReleaseId = firmwareReleaseId; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public Instant getRequestedAt() { return requestedAt; }
    public void setRequestedAt(Instant requestedAt) { this.requestedAt = requestedAt; }
    public Instant getApprovedAt() { return approvedAt; }
    public void setApprovedAt(Instant approvedAt) { this.approvedAt = approvedAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    public String getDownloadTokenHash() { return downloadTokenHash; }
    public void setDownloadTokenHash(String downloadTokenHash) { this.downloadTokenHash = downloadTokenHash; }
    public Instant getDownloadTokenExpiresAt() { return downloadTokenExpiresAt; }
    public void setDownloadTokenExpiresAt(Instant downloadTokenExpiresAt) { this.downloadTokenExpiresAt = downloadTokenExpiresAt; }
}
