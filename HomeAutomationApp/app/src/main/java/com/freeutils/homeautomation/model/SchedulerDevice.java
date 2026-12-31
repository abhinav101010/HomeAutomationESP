package com.freeutils.homeautomation.model;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;

/** A device selected by a scheduler (no credentials/keys). */
public class SchedulerDevice implements Serializable {
    @SerializedName("id")
    private long id;
    @SerializedName("name")
    private String name;
    @SerializedName("uniqueId")
    private String uniqueId;
    @SerializedName("online")
    private boolean online;

    public SchedulerDevice() {
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getUniqueId() { return uniqueId; }
    public void setUniqueId(String uniqueId) { this.uniqueId = uniqueId; }
    public boolean isOnline() { return online; }
    public void setOnline(boolean online) { this.online = online; }
}