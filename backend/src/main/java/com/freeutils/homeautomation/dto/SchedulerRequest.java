package com.freeutils.homeautomation.dto;

import com.freeutils.homeautomation.entity.Scheduler.RepeatType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Create/update payload for a scheduler. {@code relayStates} is a 4-char string
 * where position 0=D1, 1=D4, 2=D6, 3=D7 ("1"=ON, "0"=OFF).
 */
public class SchedulerRequest {

    @NotBlank(message = "Scheduler name is required")
    @Size(max = 100, message = "Scheduler name must be 100 characters or fewer")
    private String name;

    @NotNull(message = "Time is required")
    private LocalTime time;

    /** Required for ONCE; ignored (may be null) for repeating schedules. */
    private LocalDate date;

    @NotBlank(message = "Timezone is required")
    private String timezone;

    @NotNull(message = "Repeat type is required")
    private RepeatType repeatType;

    /** Required (at least one day) for WEEKLY/CUSTOM. */
    private List<Integer> repeatDays;

    @NotBlank(message = "Relay states are required")
    @Pattern(regexp = "[01]{4}", message = "Relay states must be exactly 4 characters of 0/1")
    private String relayStates;

    private Boolean enabled = true;

    /** Device IDs to include (ownership validated server-side). Required non-empty for create/update. */
    private List<Long> deviceIds;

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

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }

    public List<Long> getDeviceIds() { return deviceIds; }
    public void setDeviceIds(List<Long> deviceIds) { this.deviceIds = deviceIds; }
}
