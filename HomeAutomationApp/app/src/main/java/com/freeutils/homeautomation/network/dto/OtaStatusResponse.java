package com.freeutils.homeautomation.network.dto;

/** Owner-visible OTA job status returned by /api/ota/updates. */
public class OtaStatusResponse {
    private long deviceDbId;
    private String deviceId;
    private String deviceName;
    private String installedFirmwareVersion;
    private Long jobId;
    private String status;
    private String availableVersion;
    private String priority;
    private String releaseNotes;
    private Long firmwareSize;
    private Long releaseId;
    private String requestedAt;
    private String approvedAt;
    private String completedAt;
    private String failureReason;

    public long getDeviceDbId() { return deviceDbId; }
    public String getDeviceId() { return deviceId; }
    public String getDeviceName() { return deviceName; }
    public String getInstalledFirmwareVersion() { return installedFirmwareVersion; }
    public Long getJobId() { return jobId; }
    public String getStatus() { return status; }
    public String getAvailableVersion() { return availableVersion; }
    public String getPriority() { return priority; }
    public String getReleaseNotes() { return releaseNotes; }
    public Long getFirmwareSize() { return firmwareSize; }
    public Long getReleaseId() { return releaseId; }
    public String getRequestedAt() { return requestedAt; }
    public String getApprovedAt() { return approvedAt; }
    public String getCompletedAt() { return completedAt; }
    public String getFailureReason() { return failureReason; }
}
