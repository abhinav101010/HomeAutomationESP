package com.freeutils.homeautomation.network.dto;

import com.google.gson.annotations.SerializedName;

public class DeviceRequest {
    @SerializedName("name")
    private final String name;
    @SerializedName("uniqueId")
    private final String uniqueId;
    @SerializedName("ssid")
    private final String ssid;
    @SerializedName("password")
    private final String password;

    public DeviceRequest(String name, String uniqueId, String ssid, String password) {
        this.name = name;
        this.uniqueId = uniqueId;
        this.ssid = ssid;
        this.password = password;
    }
}
