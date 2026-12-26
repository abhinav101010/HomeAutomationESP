package com.freeutils.homeautomation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * A user-owned automation schedule. Stored in {@code hae_schedulers}.
 *
 * <p>Relay states are a 4-char string where position 0=D1, 1=D4, 2=D6, 3=D7
 * (matching {@code Device.d_status} and the TCP relay protocol). "1"=ON, "0"=OFF.
 *
 * <p>Timestamps are {@link Instant} (UTC in DB). Recurrence is evaluated in the
 * user's IANA timezone ({@link #timezone}) to handle DST correctly.
 */
@Entity
@Table(name = "hae_schedulers", indexes = {
        @Index(name = "idx_schedulers_user_nextrun", columnList = "s_user_id, s_next_run_at"),
        @Index(name = "idx_schedulers_user_enabled", columnList = "s_user_id, s_enabled")
})
public class Scheduler {

    public enum RepeatType { ONCE, DAILY, WEEKLY, CUSTOM }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "s_id")
    private Long id;

    @Column(name = "s_user_id", nullable = false)
    private Long userId;

    @Column(name = "s_name", nullable = false, length = 100)
    private String name;

    @Column(name = "s_time", nullable = false)
    private LocalTime time;

    /** Only set for ONCE schedules. */
    @Column(name = "s_date")
    private LocalDate date;

    /** IANA timezone identifier, e.g. Asia/Kolkata. */
    @Column(name = "s_timezone", nullable = false, length = 64)
    private String timezone;

    @Enumerated(EnumType.STRING)
    @Column(name = "s_repeat_type", nullable = false, length = 16)
    private RepeatType repeatType;

    /** Comma-separated 1-7 (Mon=1..Sun=7) for WEEKLY/CUSTOM. Null otherwise. */
    @Column(name = "s_repeat_days", length = 100)
    private String repeatDays;

    /** 4-char relay states: position 0=D1, 1=D4, 2=D6, 3=D7. */
    @Column(name = "s_relay_states", nullable = false, length = 4)
    private String relayStates;

    @Column(name = "s_enabled", nullable = false)
    private boolean enabled = true;

    /** One-time schedules are marked completed after execution. */
    @Column(name = "s_completed", nullable = false)
    private boolean completed = false;

    @Column(name = "s_next_run_at")
    private Instant nextRunAt;

    @Column(name = "s_last_run_at")
    private Instant lastRunAt;

    /** Lock timestamp for idempotent execution (cleared after finalize). */
    @Column(name = "s_claimed_at")
    private Instant claimedAt;

    @CreationTimestamp
    @Column(name = "s_created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "s_updated_at", nullable = false)
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public LocalTime getTime() { return time; }
    public void setTime(LocalTime time) { this.time = time; }

    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public RepeatType getRepeatType() { return repeatType; }
    public void setRepeatType(RepeatType repeatType) { this.repeatType = repeatType; }

    public String getRepeatDays() { return repeatDays; }
    public void setRepeatDays(String repeatDays) { this.repeatDays = repeatDays; }

    public String getRelayStates() { return relayStates; }
    public void setRelayStates(String relayStates) { this.relayStates = relayStates; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public boolean isCompleted() { return completed; }
    public void setCompleted(boolean completed) { this.completed = completed; }

    public Instant getNextRunAt() { return nextRunAt; }
    public void setNextRunAt(Instant nextRunAt) { this.nextRunAt = nextRunAt; }

    public Instant getLastRunAt() { return lastRunAt; }
    public void setLastRunAt(Instant lastRunAt) { this.lastRunAt = lastRunAt; }

    public Instant getClaimedAt() { return claimedAt; }
    public void setClaimedAt(Instant claimedAt) { this.claimedAt = claimedAt; }

    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    /** Parsed repeat days as a sorted set of 1-7, or empty when not applicable. */
    public java.util.Set<Integer> getRepeatDaySet() {
        if (repeatDays == null || repeatDays.isBlank()) return java.util.Collections.emptySet();
        java.util.Set<Integer> days = new java.util.LinkedHashSet<>();
        for (String part : repeatDays.split(",")) {
            try {
                int d = Integer.parseInt(part.trim());
                if (d >= 1 && d <= 7) days.add(d);
            } catch (NumberFormatException ignored) {
                // ignore malformed entries
            }
        }
        return days;
    }

    public void setRepeatDays(java.util.Collection<Integer> days) {
        if (days == null || days.isEmpty()) {
            this.repeatDays = null;
        } else {
            java.util.TreeSet<Integer> sorted = new java.util.TreeSet<>(days);
            this.repeatDays = sorted.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        }
    }
}
