package com.freeutils.homeautomation.network.dto;

import com.google.gson.annotations.SerializedName;

public class SchedulerReactivateRequest {
    @SerializedName("date")
    private String date;
    @SerializedName("time")
    private String time;
    @SerializedName("timezone")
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