package com.freeutils.homeautomation.model;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * A user-owned automation schedule. Mirrors the backend scheduler resource.
 *
 * <p>{@code time} is "HH:mm:ss", {@code date} is "yyyy-MM-dd" (ONCE only),
 * {@code relayStates} is a 4-char string with position 0=D1, 1=D4, 2=D6, 3=D7
 * ("1"=ON, "0"=OFF). Timestamps are ISO-8601 strings as returned by the API.
 */
public class Scheduler implements Serializable {
    @SerializedName("id")
    private long id;
    @SerializedName("name")
    private String name;
    @SerializedName("time")
    private String time;
    @SerializedName("date")
    private String date;
    @SerializedName("timezone")
    private String timezone;
    @SerializedName("repeatType")
    private String repeatType; // ONCE, DAILY, WEEKLY, CUSTOM
    @SerializedName("repeatDays")
    private List<Integer> repeatDays = new ArrayList<>();
    @SerializedName("relayStates")
    private String relayStates;
    @SerializedName("enabled")
    private boolean enabled;
    @SerializedName("completed")
    private boolean completed;
    @SerializedName("nextRunAt")
    private String nextRunAt;
    @SerializedName("lastRunAt")
    private String lastRunAt;
    @SerializedName("devices")
    private List<SchedulerDevice> devices = new ArrayList<>();
    @SerializedName("createdAt")
    private String createdAt;
    @SerializedName("updatedAt")
    private String updatedAt;

    public Scheduler() {
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getTime() { return time; }
    public void setTime(String time) { this.time = time; }

    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public String getRepeatType() { return repeatType; }
    public void setRepeatType(String repeatType) { this.repeatType = repeatType; }

    public List<Integer> getRepeatDays() {
        return repeatDays != null ? repeatDays : new ArrayList<>();
    }
    public void setRepeatDays(List<Integer> repeatDays) {
        this.repeatDays = repeatDays != null ? repeatDays : new ArrayList<>();
    }

    public String getRelayStates() { return relayStates; }
    public void setRelayStates(String relayStates) { this.relayStates = relayStates; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public boolean isCompleted() { return completed; }
    public void setCompleted(boolean completed) { this.completed = completed; }

    public String getNextRunAt() { return nextRunAt; }
    public void setNextRunAt(String nextRunAt) { this.nextRunAt = nextRunAt; }

    public String getLastRunAt() { return lastRunAt; }
    public void setLastRunAt(String lastRunAt) { this.lastRunAt = lastRunAt; }

    public List<SchedulerDevice> getDevices() {
        return devices != null ? devices : new ArrayList<>();
    }
    public void setDevices(List<SchedulerDevice> devices) {
        this.devices = devices != null ? devices : new ArrayList<>();
    }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }

    public boolean isOnce() { return "ONCE".equals(repeatType); }
    public boolean isWeeklyOrCustom() { return "WEEKLY".equals(repeatType) || "CUSTOM".equals(repeatType); }
}