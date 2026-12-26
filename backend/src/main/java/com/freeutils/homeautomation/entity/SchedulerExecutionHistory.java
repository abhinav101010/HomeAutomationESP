package com.freeutils.homeautomation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * Immutable-ish execution record for one scheduler occurrence. Stored in
 * {@code hae_scheduler_execution_history}. The UNIQUE(scheduler_id, occurrence_at)
 * constraint is the idempotency / duplicate-execution guard.
 */
@Entity
@Table(name = "hae_scheduler_execution_history",
        uniqueConstraints = @UniqueConstraint(name = "uq_scheduler_occurrence",
                columnNames = {"seh_scheduler_id", "seh_occurrence_at"}))
public class SchedulerExecutionHistory {

    public enum Status { PENDING, SUCCESS, PARTIAL, FAILED, SKIPPED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "seh_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seh_scheduler_id", nullable = false)
    private Scheduler scheduler;

    /** The scheduled occurrence timestamp this execution targets. */
    @Column(name = "seh_occurrence_at", nullable = false)
    private Instant occurrenceAt;

    @Column(name = "seh_executed_at")
    private Instant executedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "seh_status", nullable = false, length = 16)
    private Status status;

    /** JSON map of deviceId -> result summary. */
    @Column(name = "seh_device_results", columnDefinition = "TEXT")
    private String deviceResults;

    @Column(name = "seh_failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Scheduler getScheduler() { return scheduler; }
    public void setScheduler(Scheduler scheduler) { this.scheduler = scheduler; }

    public Instant getOccurrenceAt() { return occurrenceAt; }
    public void setOccurrenceAt(Instant occurrenceAt) { this.occurrenceAt = occurrenceAt; }

    public Instant getExecutedAt() { return executedAt; }
    public void setExecutedAt(Instant executedAt) { this.executedAt = executedAt; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public String getDeviceResults() { return deviceResults; }
    public void setDeviceResults(String deviceResults) { this.deviceResults = deviceResults; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
}
