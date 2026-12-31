package com.freeutils.homeautomation.model;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;

public class Device implements Serializable {
    @SerializedName("id")
    private long id;
    @SerializedName("name")
    private String name;
    @SerializedName("uniqueId")
    private String uniqueId;
    @SerializedName("ssid")
    private String ssid;
    @SerializedName("wifiPassword")
    private String wifiPassword;
    @SerializedName("status")
    private String status;
    @SerializedName("online")
    private boolean online; // computed live by backend (TCP authenticated session present)
    private boolean pinned; // UI-side only; never sent to the server

    public Device() {
        this.status = "0000";
    }

    public Device(long id, String name, String uniqueId, String ssid, String status) {
        this.id = id;
        this.name = name;
        this.uniqueId = uniqueId;
        this.ssid = ssid;
        this.status = normalizeStatus(status);
    }

    public long getId() { return id; }
    public String getName() { return name; }
    public String getUniqueId() { return uniqueId; }
    public String getSsid() { return ssid; }
    public String getWifiPassword() { return wifiPassword; }
    public String getStatus() { return status == null ? "0000" : status; }
    public boolean isOnline() { return online; }
    public boolean isPinned() { return pinned; }
    public void setPinned(boolean pinned) { this.pinned = pinned; }

    /** Creates an independent snapshot so UI adapters never share mutable state with callers. */
    public Device copy() {
        Device copy = new Device(id, name, uniqueId, ssid, status);
        copy.wifiPassword = wifiPassword;
        copy.online = online;
        copy.pinned = pinned;
        return copy;
    }



    public void setStatus(String status) {
        this.status = normalizeStatus(status);
    }

    public boolean isSwitchOn(int index) {
        String s = getStatus();
        return index >= 0 && index < 4 && s.charAt(index) == '1';
    }

    public String statusWithSwitch(int index, boolean on) {
        char[] chars = getStatus().toCharArray();
        if (index >= 0 && index < chars.length) {
            chars[index] = on ? '1' : '0';
        }
        return new String(chars);
    }

    private static String normalizeStatus(String status) {
        if (status != null && status.matches("[01]{4}")) {
            return status;
        }
        return "0000";
    }
}
