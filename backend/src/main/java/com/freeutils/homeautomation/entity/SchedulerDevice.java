package com.freeutils.homeautomation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Junction linking a scheduler to its selected devices. Stored in
 * {@code hae_scheduler_devices}. Enables ownership validation and avoids JSON.
 */
@Entity
@Table(name = "hae_scheduler_devices",
        uniqueConstraints = @UniqueConstraint(name = "uq_scheduler_device",
                columnNames = {"sd_scheduler_id", "sd_device_id"}))
public class SchedulerDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sd_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sd_scheduler_id", nullable = false)
    private Scheduler scheduler;

    @Column(name = "sd_device_id", nullable = false)
    private Long deviceId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Scheduler getScheduler() { return scheduler; }
    public void setScheduler(Scheduler scheduler) { this.scheduler = scheduler; }

    public Long getDeviceId() { return deviceId; }
    public void setDeviceId(Long deviceId) { this.deviceId = deviceId; }
}
