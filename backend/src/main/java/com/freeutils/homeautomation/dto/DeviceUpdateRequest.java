package com.freeutils.homeautomation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class DeviceUpdateRequest {
    @NotBlank(message = "Device name is required")
    private String name;

    @NotBlank(message = "Device ID is required")
    @Size(max = 100, message = "Device ID is too long")
    private String uniqueId;

    @NotBlank(message = "Wi-Fi SSID is required")
    private String ssid;

    @NotBlank(message = "Wi-Fi password is required")
    private String password;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getUniqueId() { return uniqueId; }
    public void setUniqueId(String uniqueId) { this.uniqueId = uniqueId; }
    public String getSsid() { return ssid; }
    public void setSsid(String ssid) { this.ssid = ssid; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}
