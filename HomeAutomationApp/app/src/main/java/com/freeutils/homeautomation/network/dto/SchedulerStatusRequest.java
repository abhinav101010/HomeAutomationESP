package com.freeutils.homeautomation.network.dto;

import com.google.gson.annotations.SerializedName;

public class SchedulerStatusRequest {
    @SerializedName("enabled")
    private boolean enabled;

    public SchedulerStatusRequest() {
    }

    public SchedulerStatusRequest(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}