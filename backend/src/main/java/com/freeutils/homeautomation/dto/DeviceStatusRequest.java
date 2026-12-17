package com.freeutils.homeautomation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public class DeviceStatusRequest {
    @NotBlank(message = "Status is required")
    @Pattern(regexp = "^[01]{4}$", message = "Status must be exactly 4 binary characters")
    private String status;

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
