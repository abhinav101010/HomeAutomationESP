package com.freeutils.homeautomation.network.dto;

public class DeviceRequest {
    private final String name;
    private final String uniqueId;
    private final String ssid;
    private final String password;

    public DeviceRequest(String name, String uniqueId, String ssid, String password) {
        this.name = name;
        this.uniqueId = uniqueId;
        this.ssid = ssid;
        this.password = password;
    }
}
