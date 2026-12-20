package com.freeutils.homeautomation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public class RelayCommandRequest {
    @NotNull(message = "relay is required")
    @Min(value = 1, message = "relay must be between 1 and 4")
    @Max(value = 4, message = "relay must be between 1 and 4")
    private Integer relay;

    @NotBlank(message = "state is required")
    @Pattern(regexp = "ON|OFF", message = "state must be ON or OFF")
    private String state;

    public Integer getRelay() { return relay; }
    public void setRelay(Integer relay) { this.relay = relay; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
}
