package com.freeutils.homeautomation.dto;

import com.freeutils.homeautomation.entity.FirmwareRelease;
import java.time.Instant;

public class FirmwareReleaseDtos {

    public static class ReleaseResponse {
        private Long id;
        private String version;
        private String priority;
        private String releaseNotes;
        private String firmwareFilename;
        private Long firmwareSize;
        private String sha256;
        private String targetDeviceType;
        private boolean active;
        private Instant createdAt;

        public ReleaseResponse() {}
        public ReleaseResponse(FirmwareRelease r) {
            this.id = r.getId();
            this.version = r.getVersion();
            this.priority = r.getPriority().name();
            this.releaseNotes = r.getReleaseNotes();
            this.firmwareFilename = r.getFirmwareFilename();
            this.firmwareSize = r.getFirmwareSize();
            this.sha256 = r.getSha256();
            this.targetDeviceType = r.getTargetDeviceType();
            this.active = r.isActive();
            this.createdAt = r.getCreatedAt();
        }
        public Long getId() { return id; }
        public String getVersion() { return version; }
        public String getPriority() { return priority; }
        public String getReleaseNotes() { return releaseNotes; }
        public String getFirmwareFilename() { return firmwareFilename; }
        public Long getFirmwareSize() { return firmwareSize; }
        public String getSha256() { return sha256; }
        public String getTargetDeviceType() { return targetDeviceType; }
        public boolean isActive() { return active; }
        public Instant getCreatedAt() { return createdAt; }
    }
}
