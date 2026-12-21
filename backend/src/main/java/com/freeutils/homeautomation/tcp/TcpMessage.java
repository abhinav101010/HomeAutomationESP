package com.freeutils.homeautomation.tcp;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class TcpMessage {
    private String type;
    private String deviceId;
    private String deviceKey;
    private String firmwareVersion;
    private Boolean success;
    private String relays;
    private String messageId;
    private String commandId;
    private Integer relay;
    private String state;
    private String reason;

    public TcpMessage() {}

    public static TcpMessage authAck(boolean success, String deviceId, String reason) {
        TcpMessage m = new TcpMessage();
        m.type = "AUTH_ACK";
        m.success = success;
        m.deviceId = deviceId;
        m.reason = reason;
        return m;
    }

    public static TcpMessage relayCommand(String commandId, int relay, String state) {
        TcpMessage m = new TcpMessage();
        m.type = "RELAY_COMMAND";
        m.commandId = commandId;
        m.relay = relay;
        m.state = state;
        return m;
    }

    public static TcpMessage commandAck(String messageId, boolean success, String reason) {
        TcpMessage m = new TcpMessage();
        m.type = "COMMAND_ACK";
        m.messageId = messageId;
        m.success = success;
        m.reason = reason;
        return m;
    }

    public static TcpMessage heartbeatAck() {
        TcpMessage m = new TcpMessage();
        m.type = "HEARTBEAT_ACK";
        return m;
    }

    public static TcpMessage syncStatus(String relays) {
        TcpMessage m = new TcpMessage();
        m.type = "SYNC_STATUS";
        m.relays = relays;
        return m;
    }

    public static TcpMessage error(String reason) {
        TcpMessage m = new TcpMessage();
        m.type = "ERROR";
        m.success = false;
        m.reason = reason;
        return m;
    }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getDeviceKey() { return deviceKey; }
    public void setDeviceKey(String deviceKey) { this.deviceKey = deviceKey; }
    public String getFirmwareVersion() { return firmwareVersion; }
    public void setFirmwareVersion(String firmwareVersion) { this.firmwareVersion = firmwareVersion; }
    public Boolean getSuccess() { return success; }
    public void setSuccess(Boolean success) { this.success = success; }
    public String getRelays() { return relays; }
    public void setRelays(String relays) { this.relays = relays; }
    public String getMessageId() { return messageId; }
    public void setMessageId(String messageId) { this.messageId = messageId; }
    public String getCommandId() { return commandId; }
    public void setCommandId(String commandId) { this.commandId = commandId; }
    public Integer getRelay() { return relay; }
    public void setRelay(Integer relay) { this.relay = relay; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}
