package com.freeutils.homeautomation.network.dto;

public class DeviceUpdateRequest {
    private final String name;
    private final String uniqueId;
    private final String ssid;
    private final String password;

    public DeviceUpdateRequest(String name, String uniqueId, String ssid, String password) {
        this.name = name;
        this.uniqueId = uniqueId;
        this.ssid = ssid;
        this.password = password;
    }
}
