package com.freeutils.homeautomation.dto;

import com.freeutils.homeautomation.entity.Scheduler.RepeatType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Read-only representation of a scheduler for the client. */
public class SchedulerResponse {
    private Long id;
    private String name;
    private LocalTime time;
    private LocalDate date;
    private String timezone;
    private RepeatType repeatType;
    private List<Integer> repeatDays;
    private String relayStates;
    private boolean enabled;
    private boolean completed;
    private Instant nextRunAt;
    private Instant lastRunAt;
    private List<SchedulerDeviceRef> devices;
    private Instant createdAt;
    private Instant updatedAt;

    public SchedulerResponse() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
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
    public List<Integer> getRepeatDays() { return repeatDays; }
    public void setRepeatDays(List<Integer> repeatDays) { this.repeatDays = repeatDays; }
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
    public List<SchedulerDeviceRef> getDevices() { return devices; }
    public void setDevices(List<SchedulerDeviceRef> devices) { this.devices = devices; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
