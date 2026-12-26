package com.freeutils.homeautomation.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Activate/deactivate payload. {@code enabled} is the desired state.
 */
public class SchedulerStatusRequest {
    @NotNull(message = "enabled is required")
    private Boolean enabled;

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
}
