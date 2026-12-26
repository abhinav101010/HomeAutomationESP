package com.freeutils.homeautomation.dto;

import java.time.Instant;

/** Read-only execution history entry. */
public class SchedulerExecutionHistoryResponse {
    private Long id;
    private Instant occurrenceAt;
    private Instant executedAt;
    private String status; // SUCCESS | PARTIAL | FAILED | SKIPPED
    private String failureReason;
    private java.util.List<SchedulerDeviceExecutionResult> deviceResults;

    public SchedulerExecutionHistoryResponse() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Instant getOccurrenceAt() { return occurrenceAt; }
    public void setOccurrenceAt(Instant occurrenceAt) { this.occurrenceAt = occurrenceAt; }
    public Instant getExecutedAt() { return executedAt; }
    public void setExecutedAt(Instant executedAt) { this.executedAt = executedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    public java.util.List<SchedulerDeviceExecutionResult> getDeviceResults() { return deviceResults; }
    public void setDeviceResults(java.util.List<SchedulerDeviceExecutionResult> deviceResults) { this.deviceResults = deviceResults; }
}
