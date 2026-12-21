package com.freeutils.homeautomation.tcp;

public final class TcpProtocol {
    private TcpProtocol() {}

    public static final String AUTH = "AUTH";
    public static final String AUTH_ACK = "AUTH_ACK";
    public static final String RELAY_STATUS = "RELAY_STATUS";
    public static final String RELAY_COMMAND = "RELAY_COMMAND";
    public static final String COMMAND_ACK = "COMMAND_ACK";
    public static final String HEARTBEAT = "HEARTBEAT";
    public static final String HEARTBEAT_ACK = "HEARTBEAT_ACK";
    public static final String SYNC_STATUS = "SYNC_STATUS";
    public static final String ERROR = "ERROR";

    public static boolean isValidRelayStatus(String status) {
        if (status == null || status.length() != 4) return false;
        for (int i = 0; i < 4; i++) {
            char c = status.charAt(i);
            if (c != '0' && c != '1') return false;
        }
        return true;
    }

    public static boolean isValidRelayIndex(Integer relay) {
        return relay != null && relay >= 1 && relay <= 4;
    }

    public static boolean isValidRelayState(String state) {
        return "ON".equals(state) || "OFF".equals(state);
    }
}
