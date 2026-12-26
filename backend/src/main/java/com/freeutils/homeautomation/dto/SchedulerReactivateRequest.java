package com.freeutils.homeautomation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Reactivate a completed one-time scheduler with a new occurrence.
 * The new date/time must be in the future (in the scheduler's timezone).
 */
public class SchedulerReactivateRequest {
    @NotNull(message = "New date is required")
    private LocalDate date;

    @NotNull(message = "New time is required")
    private LocalTime time;

    @NotBlank(message = "Timezone is required")
    private String timezone;

    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }
    public LocalTime getTime() { return time; }
    public void setTime(LocalTime time) { this.time = time; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
}
