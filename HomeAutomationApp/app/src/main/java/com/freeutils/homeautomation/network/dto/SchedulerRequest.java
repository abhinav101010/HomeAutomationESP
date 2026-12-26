package com.freeutils.homeautomation.network.dto;

import java.util.List;

/**
 * Request body for creating/updating a scheduler. {@code time} is "HH:mm:ss",
 * {@code date} is "yyyy-MM-dd" (ONCE only), {@code relayStates} is 4 chars
 * (0=D1, 1=D4, 2=D6, 3=D7; "1"=ON, "0"=OFF), {@code repeatDays} uses
 * 1=Mon .. 7=Sun (WEEKLY/CUSTOM only), {@code deviceIds} are owned device ids.
 */
public class SchedulerRequest {
    private String name;
    private String time;
    private String date;
    private String timezone;
    private String repeatType;
    private List<Integer> repeatDays;
    private String relayStates;
    private List<Long> deviceIds;
    private Boolean enabled = true;

    public SchedulerRequest() {
    }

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
    public List<Integer> getRepeatDays() { return repeatDays; }
    public void setRepeatDays(List<Integer> repeatDays) { this.repeatDays = repeatDays; }
    public String getRelayStates() { return relayStates; }
    public void setRelayStates(String relayStates) { this.relayStates = relayStates; }
    public List<Long> getDeviceIds() { return deviceIds; }
    public void setDeviceIds(List<Long> deviceIds) { this.deviceIds = deviceIds; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
}