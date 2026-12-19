package com.freeutils.homeautomation.dto;

import com.freeutils.homeautomation.entity.FirmwareRelease;
import com.freeutils.homeautomation.entity.OtaUpdateJob;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public class OtaDtos {

    public static class DeviceOtaStatusResponse {
        private Long deviceDbId;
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
        private Instant requestedAt;
        private Instant approvedAt;
        private Instant completedAt;
        private String failureReason;

        public DeviceOtaStatusResponse() {}

        public Long getDeviceDbId() { return deviceDbId; }
        public void setDeviceDbId(Long deviceDbId) { this.deviceDbId = deviceDbId; }
        public String getDeviceId() { return deviceId; }
        public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
        public String getDeviceName() { return deviceName; }
        public void setDeviceName(String deviceName) { this.deviceName = deviceName; }
        public String getInstalledFirmwareVersion() { return installedFirmwareVersion; }
        public void setInstalledFirmwareVersion(String installedFirmwareVersion) { this.installedFirmwareVersion = installedFirmwareVersion; }
        public Long getJobId() { return jobId; }
        public void setJobId(Long jobId) { this.jobId = jobId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getAvailableVersion() { return availableVersion; }
        public void setAvailableVersion(String availableVersion) { this.availableVersion = availableVersion; }
        public String getPriority() { return priority; }
        public void setPriority(String priority) { this.priority = priority; }
        public String getReleaseNotes() { return releaseNotes; }
        public void setReleaseNotes(String releaseNotes) { this.releaseNotes = releaseNotes; }
        public Long getFirmwareSize() { return firmwareSize; }
        public void setFirmwareSize(Long firmwareSize) { this.firmwareSize = firmwareSize; }
        public Long getReleaseId() { return releaseId; }
        public void setReleaseId(Long releaseId) { this.releaseId = releaseId; }
        public Instant getRequestedAt() { return requestedAt; }
        public void setRequestedAt(Instant requestedAt) { this.requestedAt = requestedAt; }
        public Instant getApprovedAt() { return approvedAt; }
        public void setApprovedAt(Instant approvedAt) { this.approvedAt = approvedAt; }
        public Instant getCompletedAt() { return completedAt; }
        public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    }

    public static class ApproveRequest {
        // no body needed; path identifies job
    }

    public static class JobActionResponse {
        private Long jobId;
        private String status;
        public JobActionResponse() {}
        public JobActionResponse(Long jobId, String status) { this.jobId = jobId; this.status = status; }
        public Long getJobId() { return jobId; }
        public String getStatus() { return status; }
    }

    public static class EspOtaCheckResponse {
        private boolean updateAvailable;
        private Long jobId;
        private String version;
        private String sha256;
        private String signature;
        private Long size;
        private String downloadUrl;
        private String downloadToken;
        private String priority;
        private String targetDeviceType;

        public boolean isUpdateAvailable() { return updateAvailable; }
        public void setUpdateAvailable(boolean updateAvailable) { this.updateAvailable = updateAvailable; }
        public Long getJobId() { return jobId; }
        public void setJobId(Long jobId) { this.jobId = jobId; }
        public String getVersion() { return version; }
        public void setVersion(String version) { this.version = version; }
        public String getSha256() { return sha256; }
        public void setSha256(String sha256) { this.sha256 = sha256; }
        public String getSignature() { return signature; }
        public void setSignature(String signature) { this.signature = signature; }
        public Long getSize() { return size; }
        public void setSize(Long size) { this.size = size; }
        public String getDownloadUrl() { return downloadUrl; }
        public void setDownloadUrl(String downloadUrl) { this.downloadUrl = downloadUrl; }
        public String getDownloadToken() { return downloadToken; }
        public void setDownloadToken(String downloadToken) { this.downloadToken = downloadToken; }
        public String getPriority() { return priority; }
        public void setPriority(String priority) { this.priority = priority; }
        public String getTargetDeviceType() { return targetDeviceType; }
        public void setTargetDeviceType(String targetDeviceType) { this.targetDeviceType = targetDeviceType; }
    }

    public static class EspOtaStatusReport {
        @NotNull
        private Long jobId;
        @NotNull
        private String status; // DOWNLOADING, INSTALLING, SUCCESS, FAILED
        private String installedVersion;
        private String failureReason;

        public Long getJobId() { return jobId; }
        public void setJobId(Long jobId) { this.jobId = jobId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getInstalledVersion() { return installedVersion; }
        public void setInstalledVersion(String installedVersion) { this.installedVersion = installedVersion; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    }

    public static class EspVersionReport {
        private String installedVersion;
        public String getInstalledVersion() { return installedVersion; }
        public void setInstalledVersion(String installedVersion) { this.installedVersion = installedVersion; }
    }

    public static class EspVersionReportResponse {
        private String reportedVersion;
        private String installedFirmwareVersion;
        private boolean updateAvailable;
        private String availableVersion;
        private Long jobId;

        public EspVersionReportResponse() {}
        public EspVersionReportResponse(String reportedVersion, String installedFirmwareVersion,
                                        boolean updateAvailable, String availableVersion, Long jobId) {
            this.reportedVersion = reportedVersion;
            this.installedFirmwareVersion = installedFirmwareVersion;
            this.updateAvailable = updateAvailable;
            this.availableVersion = availableVersion;
            this.jobId = jobId;
        }

        public String getReportedVersion() { return reportedVersion; }
        public String getInstalledFirmwareVersion() { return installedFirmwareVersion; }
        public boolean isUpdateAvailable() { return updateAvailable; }
        public String getAvailableVersion() { return availableVersion; }
        public Long getJobId() { return jobId; }
    }
}
