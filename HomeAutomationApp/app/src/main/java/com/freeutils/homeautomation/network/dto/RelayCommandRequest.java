package com.freeutils.homeautomation.network.dto;

public class RelayCommandRequest {
    private Integer relay;
    private String state;

    public RelayCommandRequest(Integer relay, String state) {
        this.relay = relay;
        this.state = state;
    }

    public Integer getRelay() { return relay; }
    public String getState() { return state; }
}
