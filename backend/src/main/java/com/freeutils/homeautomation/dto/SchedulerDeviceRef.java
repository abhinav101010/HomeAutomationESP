package com.freeutils.homeautomation.dto;

/** A selected device summary returned within a scheduler (no credentials/keys). */
public class SchedulerDeviceRef {
    private Long id;
    private String name;
    private String uniqueId;
    private boolean online;

    public SchedulerDeviceRef() {}

    public SchedulerDeviceRef(Long id, String name, String uniqueId, boolean online) {
        this.id = id;
        this.name = name;
        this.uniqueId = uniqueId;
        this.online = online;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getUniqueId() { return uniqueId; }
    public boolean isOnline() { return online; }
}
