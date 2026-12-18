package com.freeutils.homeautomation.dto;

public class DeviceDetailResponse {
    private Long id;
    private String name;
    private String uniqueId;
    private String ssid;
    private String wifiPassword;
    private String status;
    private String firmwareVersion;

    public DeviceDetailResponse(Long id, String name, String uniqueId, String ssid, String wifiPassword, String status, String firmwareVersion) {
        this.id = id;
        this.name = name;
        this.uniqueId = uniqueId;
        this.ssid = ssid;
        this.wifiPassword = wifiPassword;
        this.status = status;
        this.firmwareVersion = firmwareVersion;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getUniqueId() { return uniqueId; }
    public String getSsid() { return ssid; }
    public String getWifiPassword() { return wifiPassword; }
    public String getStatus() { return status; }
    public String getFirmwareVersion() { return firmwareVersion; }
}
