package com.freeutils.homeautomation.network.dto;

import com.google.gson.annotations.SerializedName;

public class DeviceStatusRequest {
    @SerializedName("status")
    private final String status;

    public DeviceStatusRequest(String status) {
        this.status = status;
    }
}
