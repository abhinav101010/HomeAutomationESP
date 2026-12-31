package com.freeutils.homeautomation.network.dto;

import com.google.gson.annotations.SerializedName;

public class RelayCommandRequest {
    @SerializedName("relay")
    private Integer relay;
    @SerializedName("state")
    private String state;

    public RelayCommandRequest(Integer relay, String state) {
        this.relay = relay;
        this.state = state;
    }

    public Integer getRelay() { return relay; }
    public String getState() { return state; }
}
