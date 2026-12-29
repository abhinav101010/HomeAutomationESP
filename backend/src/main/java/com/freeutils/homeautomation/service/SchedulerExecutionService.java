package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.RelayCommandRequest;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.Scheduler;
import com.freeutils.homeautomation.entity.SchedulerDevice;
import com.freeutils.homeautomation.entity.Scheduler.RepeatType;
import com.freeutils.homeautomation.entity.SchedulerExecutionHistory;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerDeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerExecutionHistoryRepository;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Server-side scheduler execution engine. Polls due schedulers, claims them
 * atomically (s_claimed_at) to prevent duplicate execution across threads/instances/
 * restarts, dispatches relay commands to each selected device through the EXISTING
 * {@link DeviceCommandService} (which persists desired state and uses the existing
 * Netty/TCP command + ack path), and records an execution-history row.
 *
 * <p>Database transactions are only held for the claim and the finalize steps —
 * never while waiting for TCP acknowledgements. Per-device failures (offline etc.)
 * are recorded independently and never abort the other devices.
 */
@Service
@ConditionalOnProperty(name = "app.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulerExecutionService {

    private static final Logger log = LoggerFactory.getLogger(SchedulerExecutionService.class);

    private final SchedulerRepository schedulerRepository;
    private final SchedulerDeviceRepository schedulerDeviceRepository;
    private final SchedulerExecutionHistoryRepository historyRepository;
    private final DeviceRepository deviceRepository;
    private final DeviceCommandService deviceCommandService;
    private final SchedulerService schedulerService;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    private final long claimStaleMs;
    private final long missedThresholdMs;

    public SchedulerExecutionService(SchedulerRepository schedulerRepository,
                                     SchedulerDeviceRepository schedulerDeviceRepository,
                                     SchedulerExecutionHistoryRepository historyRepository,
                                     DeviceRepository deviceRepository,
                                     DeviceCommandService deviceCommandService,
                                     SchedulerService schedulerService,
                                     PlatformTransactionManager txManager,
                                     ObjectMapper objectMapper,
                                     @Value("${app.scheduler.claim-stale-ms:120000}") long claimStaleMs,
                                     @Value("${app.scheduler.missed-threshold-ms:300000}") long missedThresholdMs) {
        this.schedulerRepository = schedulerRepository;
        this.schedulerDeviceRepository = schedulerDeviceRepository;
        this.historyRepository = historyRepository;
        this.deviceRepository = deviceRepository;
        this.deviceCommandService = deviceCommandService;
        this.schedulerService = schedulerService;
        this.transactionTemplate = new TransactionTemplate(txManager);
        this.objectMapper = objectMapper;
        this.claimStaleMs = claimStaleMs;
        this.missedThresholdMs = missedThresholdMs;
    }

    /** Polling entry point. Delegates per-scheduler work; never aborts the batch. */
    @Scheduled(fixedDelayString = "${app.scheduler.poll-interval-ms:5000}")
    public void scheduledPoll() {
        try {
            pollAndExecute(Instant.now());
        } catch (Exception e) {
            log.error("Scheduler poll failed", e);
        }
    }

    public void pollAndExecute(Instant now) {
        List<Scheduler> due = schedulerRepository.findDue(now);
        for (Scheduler s : due) {
            try {
                executeOne(s, now);
            } catch (Exception e) {
                log.error("Scheduler execution failed for schedulerId={}", s.getId(), e);
            }
        }
    }

    private void executeOne(Scheduler due, Instant now) {
        Instant staleCutoff = now.minusMillis(claimStaleMs);

        // Claim (and crash-recovery repair) in a short transaction. No network
        // I/O happens while a transaction is open.
        Claimed claimed = transactionTemplate.execute(status -> claimForExecution(due.getId(), now, staleCutoff));
        if (claimed == null) {
            return; // not claimable, already claimed, or recovered from a previous run
        }

        Scheduler s = schedulerRepository.findById(claimed.schedulerId()).orElse(null);
        // If the scheduler was deleted (e.g. account deletion) after claim,
        // never send commands or recreate scheduler/history rows.
        if (s == null) return;

        Instant occurrenceAt = claimed.occurrenceAt();

        // Missed-occurrence policy: occurrences more than the threshold late are
        // skipped (recorded) and the schedule advances to the next future one.
        // Missed occurrences are never replayed late.
        if (occurrenceAt.isBefore(now.minusMillis(missedThresholdMs))) {
            finalizeSkipped(s, occurrenceAt, now);
            return;
        }

        List<SchedulerDevice> links = schedulerDeviceRepository.findBySchedulerIdOrderByIdAsc(s.getId());
        List<Long> junctionIds = links.stream().map(SchedulerDevice::getDeviceId).toList();
        Map<Long, Device> owned = deviceRepository.findByIdInAndOwnerId(junctionIds, s.getUserId())
                .stream().collect(Collectors.toMap(Device::getId, d -> d));

        List<DeviceOutcome> outcomes = new ArrayList<>();
        for (Long deviceId : junctionIds) {
            Device d = owned.get(deviceId);
            if (d == null) {
                outcomes.add(new DeviceOutcome(deviceId, null, "FAILED", "Device not found or not owned"));
                continue;
            }
            outcomes.add(sendRelaysToDevice(s.getUserId(), d, s.getRelayStates()));
        }

        // Finalize in a short transaction: update scheduler + write history. No tx held during I/O above.
        transactionTemplate.executeWithoutResult(status -> finalizeExecution(s.getId(), occurrenceAt, now, outcomes));
    }

    /**
     * Atomically claims the scheduler's due occurrence. If a history row already
     * exists for that occurrence (e.g. a previous finalize was interrupted after
     * writing history but before the scheduler row was advanced — should not
     * normally happen because both are in one transaction), repairs the scheduler
     * state without re-executing. Returns null when the scheduler is not claimable.
     */
    private Claimed claimForExecution(Long schedulerId, Instant now, Instant staleCutoff) {
        Scheduler s = schedulerRepository.findById(schedulerId).orElse(null);
        if (s == null || !s.isEnabled() || s.getNextRunAt() == null || s.getNextRunAt().isAfter(now)) {
            return null;
        }
        Instant occurrenceAt = s.getNextRunAt();

        // Every occurrence gets exactly one history row. If a row already exists
        // (e.g. a previous attempt crashed after committing the claim), repair the
        // scheduler and never re-execute the occurrence.
        java.util.Optional<SchedulerExecutionHistory> existing =
                historyRepository.findBySchedulerIdAndOccurrenceAt(schedulerId, occurrenceAt);
        if (existing.isPresent()) {
            repairInterrupted(schedulerId, occurrenceAt, existing.get(), now);
            return null;
        }

        int claimed = schedulerRepository.claim(schedulerId, now, staleCutoff);
        if (claimed == 0) return null;

        // Commit the claim together with a PENDING history row. A crash before
        // finalize leaves a PENDING row, which is treated as interrupted on the
        // next poll (skipped, not replayed) — never duplicated.
        SchedulerExecutionHistory pending = new SchedulerExecutionHistory();
        pending.setScheduler(s);
        pending.setOccurrenceAt(occurrenceAt);
        pending.setStatus(SchedulerExecutionHistory.Status.PENDING);
        historyRepository.save(pending);

        return new Claimed(schedulerId, occurrenceAt);
    }

    private void repairInterrupted(Long schedulerId, Instant occurrenceAt,
                                  SchedulerExecutionHistory existing, Instant now) {
        transactionTemplate.executeWithoutResult(status -> {
            Scheduler fresh = schedulerRepository.findById(schedulerId).orElse(null);
            if (fresh == null) return; // scheduler deleted (e.g. account deletion)
            fresh.setLastRunAt(now);
            fresh.setClaimedAt(null);
            if (fresh.getRepeatType() == RepeatType.ONCE) {
                fresh.setCompleted(true);
                fresh.setEnabled(false);
                fresh.setNextRunAt(null);
            } else {
                fresh.setNextRunAt(schedulerService.computeNextRunAtAfter(fresh, occurrenceAt));
                fresh.setCompleted(false);
            }
            schedulerRepository.save(fresh);

            if (existing.getStatus() == SchedulerExecutionHistory.Status.PENDING) {
                existing.setStatus(SchedulerExecutionHistory.Status.SKIPPED);
                existing.setExecutedAt(now);
                existing.setDeviceResults("[]");
                existing.setFailureReason("Interrupted execution; not replayed");
                historyRepository.save(existing);
            }
        });
    }

    private void finalizeSkipped(Scheduler s, Instant occurrenceAt, Instant now) {
        transactionTemplate.executeWithoutResult(status -> {
            Scheduler fresh = schedulerRepository.findById(s.getId()).orElse(null);
            if (fresh == null) return; // scheduler deleted (e.g. account deletion)
            fresh.setLastRunAt(now);
            fresh.setClaimedAt(null);
            if (fresh.getRepeatType() == RepeatType.ONCE) {
                fresh.setCompleted(true);
                fresh.setEnabled(false);
                fresh.setNextRunAt(null);
            } else {
                fresh.setNextRunAt(schedulerService.computeNextRunAtAfter(fresh, occurrenceAt));
                fresh.setCompleted(false);
            }
            schedulerRepository.save(fresh);

            SchedulerExecutionHistory h = historyRepository
                    .findBySchedulerIdAndOccurrenceAt(s.getId(), occurrenceAt)
                    .orElse(null);
            if (h == null) return; // history removed (e.g. account deletion)
            h.setExecutedAt(now);
            h.setStatus(SchedulerExecutionHistory.Status.SKIPPED);
            h.setDeviceResults("[]");
            h.setFailureReason("Missed occurrence (server offline beyond threshold); not replayed");
            historyRepository.save(h);
        });
    }

    private void finalizeExecution(Long schedulerId, Instant occurrenceAt, Instant now,
                                  List<DeviceOutcome> outcomes) {
        transactionTemplate.executeWithoutResult(status -> {
            Scheduler fresh = schedulerRepository.findById(schedulerId).orElse(null);
            if (fresh == null) return; // scheduler deleted (e.g. account deletion)
            fresh.setLastRunAt(now);
            fresh.setClaimedAt(null);

            boolean allSuccess = outcomes.stream().allMatch(o -> o.success);
            boolean anySuccess = outcomes.stream().anyMatch(o -> o.success);
            boolean anyOffline = outcomes.stream().anyMatch(o -> "OFFLINE".equals(o.status));

            SchedulerExecutionHistory.Status execStatus;
            if (fresh.getRepeatType() == RepeatType.ONCE) {
                execStatus = allSuccess ? SchedulerExecutionHistory.Status.SUCCESS
                        : (anySuccess ? SchedulerExecutionHistory.Status.PARTIAL : SchedulerExecutionHistory.Status.FAILED);
                fresh.setCompleted(true);
                fresh.setEnabled(false);
                fresh.setNextRunAt(null);
            } else {
                execStatus = allSuccess ? SchedulerExecutionHistory.Status.SUCCESS
                        : (anySuccess ? SchedulerExecutionHistory.Status.PARTIAL : SchedulerExecutionHistory.Status.FAILED);
                Instant next = schedulerService.computeNextRunAtAfter(fresh, occurrenceAt);
                fresh.setNextRunAt(next);
                fresh.setCompleted(false);
            }

            schedulerRepository.save(fresh);

            SchedulerExecutionHistory h = historyRepository
                    .findBySchedulerIdAndOccurrenceAt(schedulerId, occurrenceAt)
                    .orElse(null);
            if (h == null) return; // history removed (e.g. account deletion)
            h.setExecutedAt(now);
            h.setStatus(execStatus);
            h.setDeviceResults(toJson(outcomes));
            if (anyOffline) {
                h.setFailureReason("One or more devices offline");
            } else if (!allSuccess) {
                h.setFailureReason("One or more relay commands not acknowledged");
            } else {
                h.setFailureReason(null);
            }
            historyRepository.save(h);
        });
    }

    /** Sends all four relay states to one device via the existing command path. */
    private DeviceOutcome sendRelaysToDevice(Long ownerId, Device device, String relayStates) {
        int acknowledged = 0;
        boolean anyOffline = false;
        StringBuilder messages = new StringBuilder();
        for (int relay = 1; relay <= 4; relay++) {
            char c = relayStates.charAt(relay - 1);
            String state = c == '1' ? "ON" : "OFF";
            try {
                ResponseEntity<ApiResponse<Map<String, Object>>> resp =
                        deviceCommandService.sendRelayCommand(ownerId, device.getId(),
                                relayRequest(relay, state));
                ApiResponse<Map<String, Object>> body = resp.getBody();
                Map<String, Object> data = body != null && body.getData() != null ? body.getData() : Map.of();
                boolean deviceOnline = Boolean.TRUE.equals(data.get("deviceOnline"));
                boolean sent = Boolean.TRUE.equals(data.get("sent"));
                boolean acknowledgedFlag = Boolean.TRUE.equals(data.get("acknowledged"));
                if (!deviceOnline) anyOffline = true;
                if (acknowledgedFlag) acknowledged++;
                if (sent && !acknowledgedFlag) {
                    if (messages.length() > 0) messages.append("; ");
                    messages.append("relay ").append(relay).append(" unconfirmed");
                }
            } catch (Exception e) {
                if (messages.length() > 0) messages.append("; ");
                messages.append("relay ").append(relay).append(" error");
            }
        }
        String status;
        if (anyOffline) {
            status = "OFFLINE";
        } else if (acknowledged == 4) {
            status = "SUCCESS";
        } else {
            status = "FAILED";
        }
        String message = messages.length() == 0 ? (status.equals("SUCCESS") ? "All relays applied" : "See device results")
                : messages.toString();
        return new DeviceOutcome(device.getId(), device.getName(), status, message);
    }

    private RelayCommandRequest relayRequest(int relay, String state) {
        RelayCommandRequest r = new RelayCommandRequest();
        r.setRelay(relay);
        r.setState(state);
        return r;
    }

    private String toJson(List<DeviceOutcome> outcomes) {
        try {
            List<Map<String, Object>> list = new ArrayList<>();
            for (DeviceOutcome o : outcomes) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("deviceId", o.deviceId);
                m.put("deviceName", o.deviceName);
                m.put("status", o.status);
                m.put("message", o.message);
                list.add(m);
            }
            return objectMapper.writeValueAsString(list);
        } catch (Exception e) {
            return "[]";
        }
    }

    private static final class DeviceOutcome {
        final Long deviceId;
        final String deviceName;
        final String status;
        final String message;
        final boolean success;

        DeviceOutcome(Long deviceId, String deviceName, String status, String message) {
            this.deviceId = deviceId;
            this.deviceName = deviceName;
            this.status = status;
            this.message = message;
            this.success = "SUCCESS".equals(status);
        }
    }

    private record Claimed(Long schedulerId, Instant occurrenceAt) {
    }
}
