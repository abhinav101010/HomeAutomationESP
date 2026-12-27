package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.SchedulerDeviceExecutionResult;
import com.freeutils.homeautomation.dto.SchedulerDeviceRef;
import com.freeutils.homeautomation.dto.SchedulerExecutionHistoryResponse;
import com.freeutils.homeautomation.dto.SchedulerReactivateRequest;
import com.freeutils.homeautomation.dto.SchedulerRequest;
import com.freeutils.homeautomation.dto.SchedulerResponse;
import com.freeutils.homeautomation.dto.SchedulerStatusRequest;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.Scheduler;
import com.freeutils.homeautomation.entity.SchedulerDevice;
import com.freeutils.homeautomation.entity.SchedulerExecutionHistory;
import com.freeutils.homeautomation.entity.Scheduler.RepeatType;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerDeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerExecutionHistoryRepository;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Owner-scoped scheduler CRUD and recurrence logic. All mutations verify the
 * scheduler belongs to {@code ownerId} and that every selected device belongs to
 * the same owner. Recurrence is evaluated in each scheduler's IANA timezone.
 */
@Service
public class SchedulerService {

    private final SchedulerRepository schedulerRepository;
    private final SchedulerDeviceRepository schedulerDeviceRepository;
    private final SchedulerExecutionHistoryRepository historyRepository;
    private final DeviceRepository deviceRepository;
    private final DeviceConnectionManager connectionManager;
    private final ObjectMapper objectMapper;

    public SchedulerService(SchedulerRepository schedulerRepository,
                            SchedulerDeviceRepository schedulerDeviceRepository,
                            SchedulerExecutionHistoryRepository historyRepository,
                            DeviceRepository deviceRepository,
                            DeviceConnectionManager connectionManager,
                            ObjectMapper objectMapper) {
        this.schedulerRepository = schedulerRepository;
        this.schedulerDeviceRepository = schedulerDeviceRepository;
        this.historyRepository = historyRepository;
        this.deviceRepository = deviceRepository;
        this.connectionManager = connectionManager;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------
    // CRUD
    // ------------------------------------------------------------------

    /** Creates a scheduler and persists its device selection atomically. */
    @Transactional
    public SchedulerResponse createWithDevices(Long ownerId, SchedulerRequest request, List<Long> deviceIds) {
        validateRequest(request);
        validateDevicesOwned(ownerId, deviceIds);
        Scheduler s = new Scheduler();
        applyRequest(s, request, ownerId);
        s.setNextRunAt(computeNextRunAt(s, Instant.now()));
        if (s.getRepeatType() == RepeatType.ONCE && !s.getNextRunAt().isAfter(Instant.now())) {
            throw new BadRequestException("One-time schedule must be in the future");
        }
        if (s.getRepeatType() == RepeatType.ONCE) {
            s.setCompleted(false);
        }
        Scheduler saved = schedulerRepository.save(s);
        for (Long deviceId : deviceIds) {
            schedulerDeviceRepository.save(newSchedulerDevice(saved, deviceId));
        }
        return toResponse(saved);
    }

    @Transactional
    public SchedulerResponse update(Long ownerId, Long schedulerId, SchedulerRequest request, List<Long> deviceIds) {
        Scheduler s = loadOwned(ownerId, schedulerId);
        validateRequest(request);
        validateDevicesOwned(ownerId, deviceIds);
        applyRequest(s, request, ownerId);
        s.setNextRunAt(computeNextRunAt(s, Instant.now()));
        if (s.getRepeatType() == RepeatType.ONCE && !s.getNextRunAt().isAfter(Instant.now())) {
            throw new BadRequestException("One-time schedule must be in the future");
        }
        if (s.getRepeatType() == RepeatType.ONCE) {
            s.setCompleted(false);
        }
        schedulerDeviceRepository.deleteBySchedulerId(schedulerId);
        for (Long deviceId : deviceIds) {
            schedulerDeviceRepository.save(newSchedulerDevice(s, deviceId));
        }
        return toResponse(s);
    }

    @Transactional
    public void delete(Long ownerId, Long schedulerId) {
        Scheduler s = loadOwned(ownerId, schedulerId);
        historyRepository.deleteBySchedulerId(schedulerId);
        schedulerDeviceRepository.deleteBySchedulerId(schedulerId);
        schedulerRepository.delete(s);
    }

    @Transactional(readOnly = true)
    public List<SchedulerResponse> list(Long ownerId) {
        return schedulerRepository.findByUserIdOrderByIdDesc(ownerId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public SchedulerResponse get(Long ownerId, Long schedulerId) {
        return toResponse(loadOwned(ownerId, schedulerId));
    }

    @Transactional(readOnly = true)
    public List<SchedulerExecutionHistoryResponse> history(Long ownerId, Long schedulerId) {
        loadOwned(ownerId, schedulerId); // ownership check
        return historyRepository.findBySchedulerIdOrderByIdDesc(schedulerId).stream()
                .map(this::toHistoryResponse)
                .toList();
    }

    private SchedulerExecutionHistoryResponse toHistoryResponse(SchedulerExecutionHistory h) {
        SchedulerExecutionHistoryResponse r = new SchedulerExecutionHistoryResponse();
        r.setId(h.getId());
        r.setOccurrenceAt(h.getOccurrenceAt());
        r.setExecutedAt(h.getExecutedAt());
        r.setStatus(h.getStatus().name());
        r.setFailureReason(h.getFailureReason());
        // Parse per-device results from the JSON blob.
        try {
            r.setDeviceResults(objectMapper.readValue(h.getDeviceResults() == null ? "[]" : h.getDeviceResults(),
                    new com.fasterxml.jackson.core.type.TypeReference<java.util.List<SchedulerDeviceExecutionResult>>() {}));
        } catch (Exception e) {
            r.setDeviceResults(new java.util.ArrayList<>());
        }
        return r;
    }

    @Transactional
    public SchedulerResponse setEnabled(Long ownerId, Long schedulerId, SchedulerStatusRequest request) {
        Scheduler s = loadOwned(ownerId, schedulerId);
        boolean enabled = Boolean.TRUE.equals(request.getEnabled());
        Instant now = Instant.now();
        if (enabled) {
            if (s.getRepeatType() == RepeatType.ONCE) {
                // Re-activating a one-time schedule: schedule its next single future
                // occurrence (today if the configured time has not passed, else tomorrow).
                // A previously-executed one-time schedule can be activated again for a
                // new single occurrence; clear the internal completed flag.
                if (s.getNextRunAt() == null || !s.getNextRunAt().isAfter(now)) {
                    s.setNextRunAt(computeNextOneTimeRunAt(s, now));
                }
                s.setCompleted(false);
            } else {
                if (s.getNextRunAt() == null || s.getNextRunAt().isBefore(now)) {
                    s.setNextRunAt(computeNextRunAt(s, now));
                }
            }
        }
        s.setEnabled(enabled);
        return toResponse(s);
    }

    /**
     * Computes the next future occurrence of a one-time schedule's configured time.
     * Runs today if the time has not yet passed in the scheduler's timezone, otherwise
     * tomorrow. Updates {@code s_date} to the chosen date so it displays correctly.
     */
    private Instant computeNextOneTimeRunAt(Scheduler s, Instant after) {
        ZoneId zone = resolveZone(s.getTimezone());
        ZonedDateTime afterZ = after.atZone(zone);
        LocalDate d = afterZ.toLocalDate();
        LocalDateTime cand = LocalDateTime.of(d, s.getTime());
        if (!cand.atZone(zone).toInstant().isAfter(after)) {
            cand = cand.plusDays(1);
            d = cand.toLocalDate();
        }
        s.setDate(d);
        return cand.atZone(zone).toInstant();
    }

    @Transactional
    public SchedulerResponse reactivate(Long ownerId, Long schedulerId, SchedulerReactivateRequest request) {
        Scheduler s = loadOwned(ownerId, schedulerId);
        if (s.getRepeatType() != RepeatType.ONCE) {
            throw new BadRequestException("Only one-time schedules can be reactivated");
        }
        ZoneId zone = resolveZone(request.getTimezone());
        Instant newRun = Instant.from(LocalDateTime.of(request.getDate(), request.getTime())
                .atZone(zone).toInstant());
        if (!newRun.isAfter(Instant.now())) {
            throw new BadRequestException("Reactivation date/time must be in the future");
        }
        s.setDate(request.getDate());
        s.setTime(request.getTime());
        s.setTimezone(request.getTimezone());
        s.setCompleted(false);
        s.setEnabled(true);
        s.setNextRunAt(newRun);
        return toResponse(s);
    }

    // ------------------------------------------------------------------
    // Internal helpers
    // ------------------------------------------------------------------

    private Scheduler loadOwned(Long ownerId, Long schedulerId) {
        return schedulerRepository.findByIdAndUserId(schedulerId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Scheduler not found"));
    }

    private void applyRequest(Scheduler s, SchedulerRequest request, Long ownerId) {
        s.setName(request.getName().trim());
        s.setTime(request.getTime());
        s.setTimezone(request.getTimezone());
        s.setRepeatType(request.getRepeatType());
        s.setRelayStates(request.getRelayStates());
        s.setUserId(ownerId);
        if (request.getRepeatType() == RepeatType.ONCE) {
            s.setDate(request.getDate());
            s.setRepeatDays((String) null);
        } else {
            s.setDate(null);
            s.setRepeatDays(normalizeDays(request.getRepeatDays(), request.getRepeatType()));
        }
        if (request.getEnabled() != null) {
            s.setEnabled(request.getEnabled());
        }
    }

    /**
     * Validates repeat days against the repeat type and the 1-7 range.
     * Returns the normalized (comma-separated, sorted) day string for WEEKLY/CUSTOM.
     */
    private String normalizeDays(List<Integer> days, RepeatType type) {
        if (type == RepeatType.ONCE || type == RepeatType.DAILY) {
            if (days != null && !days.isEmpty()) {
                throw new BadRequestException("repeatDays is not used for this repeat type");
            }
            return null;
        }
        if (days == null || days.isEmpty()) {
            throw new BadRequestException("At least one repeat day is required for " + type);
        }
        Set<Integer> valid = new TreeSet<>();
        for (Integer d : days) {
            if (d == null || d < 1 || d > 7) {
                throw new BadRequestException("Repeat days must be between 1 (Mon) and 7 (Sun)");
            }
            valid.add(d);
        }
        return valid.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
    }

    private void validateRequest(SchedulerRequest request) {
        if (request.getName() == null || request.getName().isBlank()) {
            throw new BadRequestException("Scheduler name is required");
        }
        if (request.getTime() == null) {
            throw new BadRequestException("Schedule time is required");
        }
        if (request.getTimezone() == null || request.getTimezone().isBlank()) {
            throw new BadRequestException("Timezone is required");
        }
        resolveZone(request.getTimezone());
        if (request.getRelayStates() == null || !request.getRelayStates().matches("[01]{4}")) {
            throw new BadRequestException("Relay states must be exactly 4 characters of 0/1");
        }
        if (request.getRepeatType() == null) {
            throw new BadRequestException("Repeat type is required");
        }
        normalizeDays(request.getRepeatDays(), request.getRepeatType());
        if (request.getRepeatType() == RepeatType.ONCE && request.getDate() == null) {
            throw new BadRequestException("Date is required for one-time schedules");
        }
    }

    private void validateDevicesOwned(Long ownerId, List<Long> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) {
            throw new BadRequestException("At least one device must be selected");
        }
        Set<Long> unique = new HashSet<>(deviceIds);
        List<Device> owned = deviceRepository.findByIdInAndOwnerId(new ArrayList<>(unique), ownerId);
        if (owned.size() != unique.size()) {
            throw new BadRequestException("One or more devices do not belong to you");
        }
    }

    private SchedulerDevice newSchedulerDevice(Scheduler s, Long deviceId) {
        SchedulerDevice sd = new SchedulerDevice();
        sd.setScheduler(s);
        sd.setDeviceId(deviceId);
        return sd;
    }

    private ZoneId resolveZone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (Exception e) {
            throw new BadRequestException("Invalid timezone: " + timezone);
        }
    }

    /**
     * Computes the next execution instant for a schedule. For ONCE it uses
     * s_date+s_time; for recurring it finds the next future occurrence from
     * {@code after}.
     */
    private Instant computeNextRunAt(Scheduler s, Instant after) {
        ZoneId zone = resolveZone(s.getTimezone());
        if (s.getRepeatType() == RepeatType.ONCE) {
            if (s.getDate() == null) {
                throw new BadRequestException("Date is required for one-time schedules");
            }
            return Instant.from(LocalDateTime.of(s.getDate(), s.getTime()).atZone(zone).toInstant());
        }
        return nextOccurrenceAfter(after, s.getTime(), zone, s.getRepeatType(), s.getRepeatDaySet());
    }

    /**
     * Public helper for the execution engine: next recurring occurrence strictly
     * after {@code after}, or null for ONCE schedules (handled as completion).
     */
    public Instant computeNextRunAtAfter(Scheduler s, Instant after) {
        if (s.getRepeatType() == RepeatType.ONCE) {
            return null;
        }
        return nextOccurrenceAfter(after, s.getTime(), resolveZone(s.getTimezone()),
                s.getRepeatType(), s.getRepeatDaySet());
    }

    /**
     * Returns the next occurrence strictly after {@code after}, matching the local
     * wall-clock time in {@code zone} and the repeat rule. DST-aware: local time
     * is resolved in the zone (gaps shift forward, overlaps pick the first offset).
     */
    private Instant nextOccurrenceAfter(Instant after, LocalTime time, ZoneId zone,
                                        RepeatType type, Set<Integer> days) {
        ZonedDateTime afterZ = Instant.ofEpochMilli(after.toEpochMilli()).atZone(zone);
        LocalDate start = afterZ.toLocalDate();

        if (type == RepeatType.DAILY) {
            LocalDateTime cand = LocalDateTime.of(start, time);
            if (!cand.atZone(zone).toInstant().isAfter(after)) {
                cand = cand.plusDays(1);
            }
            return cand.atZone(zone).toInstant();
        }

        // WEEKLY / CUSTOM: iterate forward up to 14 days for a matching weekday.
        for (int i = 0; i <= 14; i++) {
            LocalDate d = start.plusDays(i);
            int dow = d.getDayOfWeek().getValue(); // Mon=1 .. Sun=7
            if (days.contains(dow)) {
                ZonedDateTime z = LocalDateTime.of(d, time).atZone(zone);
                if (z.toInstant().isAfter(after)) {
                    return z.toInstant();
                }
            }
        }
        throw new IllegalStateException("Unable to compute next occurrence");
    }

    // ------------------------------------------------------------------
    // Response mapping
    // ------------------------------------------------------------------

    private SchedulerResponse toResponse(Scheduler s) {
        SchedulerResponse r = new SchedulerResponse();
        r.setId(s.getId());
        r.setName(s.getName());
        r.setTime(s.getTime());
        r.setDate(s.getDate());
        r.setTimezone(s.getTimezone());
        r.setRepeatType(s.getRepeatType());
        r.setRepeatDays(new ArrayList<>(s.getRepeatDaySet()));
        r.setRelayStates(s.getRelayStates());
        r.setEnabled(s.isEnabled());
        r.setCompleted(s.isCompleted());
        r.setNextRunAt(s.getNextRunAt());
        r.setLastRunAt(s.getLastRunAt());
        r.setCreatedAt(s.getCreatedAt());
        r.setUpdatedAt(s.getUpdatedAt());

        List<SchedulerDeviceRef> refs = new ArrayList<>();
        for (SchedulerDevice sd : schedulerDeviceRepository.findBySchedulerIdOrderByIdAsc(s.getId())) {
            Device d = deviceRepository.findById(sd.getDeviceId()).orElse(null);
            if (d == null) continue; // device deleted; junction is cascaded on delete
            refs.add(new SchedulerDeviceRef(d.getId(), d.getName(), d.getUniqueId(),
                    connectionManager.isDeviceOnline(d.getUniqueId())));
        }
        r.setDevices(refs);
        return r;
    }
}
