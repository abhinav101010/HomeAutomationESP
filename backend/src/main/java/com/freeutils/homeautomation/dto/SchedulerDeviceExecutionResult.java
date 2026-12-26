package com.freeutils.homeautomation.dto;

/** Per-device execution result embedded in a scheduler execution record. */
public class SchedulerDeviceExecutionResult {
    private Long deviceId;
    private String deviceName;
    private String status; // SUCCESS | OFFLINE | FAILED
    private String message;

    public SchedulerDeviceExecutionResult() {}

    public SchedulerDeviceExecutionResult(Long deviceId, String deviceName, String status, String message) {
        this.deviceId = deviceId;
        this.deviceName = deviceName;
        this.status = status;
        this.message = message;
    }

    public Long getDeviceId() { return deviceId; }
    public String getDeviceName() { return deviceName; }
    public String getStatus() { return status; }
    public String getMessage() { return message; }
}
