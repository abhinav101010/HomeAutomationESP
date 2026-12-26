package com.freeutils.homeautomation.network.dto;

public class SchedulerStatusRequest {
    private boolean enabled;

    public SchedulerStatusRequest() {
    }

    public SchedulerStatusRequest(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}