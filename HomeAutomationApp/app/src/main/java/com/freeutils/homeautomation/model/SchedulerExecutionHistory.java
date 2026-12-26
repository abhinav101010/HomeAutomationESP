package com.freeutils.homeautomation.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** One execution of a scheduler (idempotent per occurrence). */
public class SchedulerExecutionHistory implements Serializable {
    private long id;
    private String occurrenceAt;
    private String executedAt;
    private String status; // SUCCESS, PARTIAL, FAILED, SKIPPED
    private String failureReason;
    private List<SchedulerDeviceResult> deviceResults = new ArrayList<>();

    public SchedulerExecutionHistory() {
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getOccurrenceAt() { return occurrenceAt; }
    public void setOccurrenceAt(String occurrenceAt) { this.occurrenceAt = occurrenceAt; }
    public String getExecutedAt() { return executedAt; }
    public void setExecutedAt(String executedAt) { this.executedAt = executedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    public List<SchedulerDeviceResult> getDeviceResults() {
        return deviceResults != null ? deviceResults : new ArrayList<>();
    }
    public void setDeviceResults(List<SchedulerDeviceResult> deviceResults) {
        this.deviceResults = deviceResults != null ? deviceResults : new ArrayList<>();
    }
}