package com.freeutils.homeautomation.network.dto;

/** Parsed relay-command response data. Backend persists status before delivery,
 *  so a response body with a valid status is authoritative for local UI state. */
import com.google.gson.annotations.SerializedName;

public class RelayCommandResult {
    @SerializedName("message")
    private final String message;
    @SerializedName("status")
    private final String status;
    @SerializedName("deviceOnline")
    private final boolean deviceOnline;
    @SerializedName("queued")
    private final boolean queued;
    @SerializedName("sent")
    private final boolean sent;
    @SerializedName("acknowledged")
    private final boolean acknowledged;

    public RelayCommandResult(String message, String status, boolean deviceOnline,
                              boolean queued, boolean sent, boolean acknowledged) {
        this.message = message;
        this.status = status;
        this.deviceOnline = deviceOnline;
        this.queued = queued;
        this.sent = sent;
        this.acknowledged = acknowledged;
    }

    public String getMessage() { return message; }
    public String getStatus() { return status; }
    public boolean isDeviceOnline() { return deviceOnline; }
    public boolean isQueued() { return queued; }
    public boolean isSent() { return sent; }
    public boolean isAcknowledged() { return acknowledged; }
}
