package com.freeutils.homeautomation.model;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;

/** Per-device result for one scheduler execution (history detail). */
public class SchedulerDeviceResult implements Serializable {
    @SerializedName("deviceId")
    private long deviceId;
    @SerializedName("deviceName")
    private String deviceName;
    @SerializedName("status")
    private String status; // SUCCESS, OFFLINE, FAILED
    @SerializedName("message")
    private String message;

    public SchedulerDeviceResult() {
    }

    public long getDeviceId() { return deviceId; }
    public void setDeviceId(long deviceId) { this.deviceId = deviceId; }
    public String getDeviceName() { return deviceName; }
    public void setDeviceName(String deviceName) { this.deviceName = deviceName; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}