package com.freeutils.homeautomation.dto;

/** Response payload for POST /api/esp/ota/{deviceId}/session-token. */
public class EspSessionTokenResponse {

    private String token;
    private String deviceKey;
    private long expiresInMs;

    public EspSessionTokenResponse() {}

    public EspSessionTokenResponse(String token, String deviceKey, long expiresInMs) {
        this.token = token;
        this.deviceKey = deviceKey;
        this.expiresInMs = expiresInMs;
    }

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }

    public String getDeviceKey() { return deviceKey; }
    public void setDeviceKey(String deviceKey) { this.deviceKey = deviceKey; }

    public long getExpiresInMs() { return expiresInMs; }
    public void setExpiresInMs(long expiresInMs) { this.expiresInMs = expiresInMs; }
}
