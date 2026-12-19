package com.freeutils.homeautomation.dto;

import jakarta.validation.constraints.NotBlank;

/** DTOs for the simplified automatic ESP OTA check endpoint. */
public class OtaDtos {

    /** Request sent by the ESP on every OTA check (also reports the installed version). */
    public static class EspOtaCheckRequest {
        @NotBlank
        private String installedVersion;

        public String getInstalledVersion() { return installedVersion; }
        public void setInstalledVersion(String installedVersion) { this.installedVersion = installedVersion; }
    }

    /** JSON response when no update is available. */
    public static class EspOtaCheckResponse {
        private boolean updateAvailable;
        private String currentVersion;
        private String latestVersion;

        public EspOtaCheckResponse() {}

        public EspOtaCheckResponse(boolean updateAvailable, String currentVersion, String latestVersion) {
            this.updateAvailable = updateAvailable;
            this.currentVersion = currentVersion;
            this.latestVersion = latestVersion;
        }

        public boolean isUpdateAvailable() { return updateAvailable; }
        public String getCurrentVersion() { return currentVersion; }
        public String getLatestVersion() { return latestVersion; }
    }
}
