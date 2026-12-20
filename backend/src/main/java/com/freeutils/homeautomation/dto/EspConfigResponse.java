package com.freeutils.homeautomation.dto;

/** Response payload for GET /api/esp/config/{deviceId}. */
public class EspConfigResponse {
    private String deviceId;
    private String ssid;
    private String password;
    private String d_status;
    private String deviceKey;
    private String httpDeviceKey;

    public EspConfigResponse() {}

    public EspConfigResponse(String deviceId, String ssid, String password, String d_status,
                             String deviceKey, String httpDeviceKey) {
        this.deviceId = deviceId;
        this.ssid = ssid;
        this.password = password;
        this.d_status = d_status;
        this.deviceKey = deviceKey;
        this.httpDeviceKey = httpDeviceKey;
    }

    public String getDeviceId() { return deviceId; }
    public String getSsid() { return ssid; }
    public String getPassword() { return password; }
    public String getD_status() { return d_status; }
    public String getDeviceKey() { return deviceKey; }
    public String getHttpDeviceKey() { return httpDeviceKey; }
}
