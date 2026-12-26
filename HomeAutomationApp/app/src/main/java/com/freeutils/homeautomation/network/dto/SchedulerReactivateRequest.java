package com.freeutils.homeautomation.network.dto;

public class SchedulerReactivateRequest {
    private String date;
    private String time;
    private String timezone;

    public SchedulerReactivateRequest() {
    }

    public SchedulerReactivateRequest(String date, String time, String timezone) {
        this.date = date;
        this.time = time;
        this.timezone = timezone;
    }

    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }
    public String getTime() { return time; }
    public void setTime(String time) { this.time = time; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
}