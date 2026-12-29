package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.Scheduler;
import com.freeutils.homeautomation.entity.SchedulerDevice;
import com.freeutils.homeautomation.entity.SchedulerExecutionHistory;
import com.freeutils.homeautomation.entity.Scheduler.RepeatType;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerDeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerExecutionHistoryRepository;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SchedulerExecutionServiceTest {

    private static final Instant OCCURRENCE = Instant.parse("2026-01-05T03:30:00Z"); // 09:00 IST
    private static final Instant NEXT_DAY = Instant.parse("2026-01-06T03:30:00Z");

    private SchedulerRepository schedulerRepository;
    private SchedulerDeviceRepository schedulerDeviceRepository;
    private SchedulerExecutionHistoryRepository historyRepository;
    private DeviceRepository deviceRepository;
    private DeviceCommandService deviceCommandService;
    private DeviceConnectionManager connectionManager;
    private SchedulerExecutionService engine;
    private final ArgumentCaptor<SchedulerExecutionHistory> historyCaptor =
            ArgumentCaptor.forClass(SchedulerExecutionHistory.class);
    private final AtomicReference<SchedulerExecutionHistory> pendingRef = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        schedulerRepository = mock(SchedulerRepository.class);
        schedulerDeviceRepository = mock(SchedulerDeviceRepository.class);
        historyRepository = mock(SchedulerExecutionHistoryRepository.class);
        deviceRepository = mock(DeviceRepository.class);
        deviceCommandService = mock(DeviceCommandService.class);
        connectionManager = mock(DeviceConnectionManager.class);

        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(mock(org.springframework.transaction.TransactionStatus.class));

        when(historyRepository.save(any(SchedulerExecutionHistory.class))).thenAnswer(inv -> {
            SchedulerExecutionHistory saved = inv.getArgument(0);
            pendingRef.set(saved);
            return saved;
        });
        when(historyRepository.findBySchedulerIdAndOccurrenceAt(any(), any()))
                .thenAnswer(inv -> Optional.ofNullable(pendingRef.get()));

        SchedulerService schedulerService = new SchedulerService(schedulerRepository,
                schedulerDeviceRepository, historyRepository, deviceRepository, connectionManager,
                new ObjectMapper());
        engine = new SchedulerExecutionService(schedulerRepository, schedulerDeviceRepository,
                historyRepository, deviceRepository, deviceCommandService, schedulerService,
                txManager, new ObjectMapper(), 120_000, 60_000);
    }

    private Device device(long id) {
        Device d = new Device();
        d.setId(id);
        d.setOwnerId(10L);
        d.setUniqueId("ESP" + id);
        d.setName("Dev" + id);
        d.setStatus("0000");
        return d;
    }

    private Scheduler scheduler(RepeatType type, Instant nextRunAt, String relayStates) {
        Scheduler s = new Scheduler();
        s.setId(1L);
        s.setUserId(10L);
        s.setName("Test schedule");
        s.setTime(LocalTime.of(9, 0));
        s.setTimezone("Asia/Kolkata");
        s.setRepeatType(type);
        s.setRelayStates(relayStates);
        s.setNextRunAt(nextRunAt);
        s.setEnabled(true);
        s.setCompleted(false);
        return s;
    }

    private List<SchedulerDevice> linksFor(Scheduler s, Long... deviceIds) {
        List<SchedulerDevice> links = new ArrayList<>();
        for (Long deviceId : deviceIds) {
            SchedulerDevice link = new SchedulerDevice();
            link.setScheduler(s);
            link.setDeviceId(deviceId);
            links.add(link);
        }
        return links;
    }

    private void stubDue(Scheduler s, Instant now) {
        when(schedulerRepository.findDue(now)).thenReturn(List.of(s));
        when(schedulerRepository.findById(s.getId())).thenReturn(Optional.of(s));
        when(schedulerRepository.claim(anyLong(), any(), any())).thenReturn(1);
        when(schedulerDeviceRepository.findBySchedulerIdOrderByIdAsc(s.getId()))
                .thenReturn(linksFor(s, 1L, 2L));
        when(deviceRepository.findByIdInAndOwnerId(any(), anyLong()))
                .thenReturn(List.of(device(1L), device(2L)));
    }

    private void stubCommands(boolean online, boolean acknowledged) {
        when(deviceCommandService.sendRelayCommand(any(), anyLong(), any()))
                .thenReturn(ResponseEntity.ok(new ApiResponse<>(true, "ok", Map.of(
                        "deviceOnline", online,
                        "sent", online,
                        "acknowledged", acknowledged))));
    }

    private SchedulerExecutionHistory singleHistory() {
        verify(historyRepository, org.mockito.Mockito.atLeastOnce()).save(historyCaptor.capture());
        List<SchedulerExecutionHistory> all = new ArrayList<>(historyCaptor.getAllValues());
        assertFalse(all.isEmpty());
        return all.get(all.size() - 1);
    }

    // ------------------------------------------------------------------
    // Recurring execution
    // ------------------------------------------------------------------

    @Test
    void recurringSuccessAdvancesNextRunAndRecordsHistory() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        stubDue(s, OCCURRENCE);
        stubCommands(true, true);

        engine.pollAndExecute(OCCURRENCE);

        SchedulerExecutionHistory h = singleHistory();
        assertEquals(SchedulerExecutionHistory.Status.SUCCESS, h.getStatus());
        assertEquals(OCCURRENCE, h.getOccurrenceAt());
        assertNotNull(h.getExecutedAt());

        assertEquals(NEXT_DAY, s.getNextRunAt());
        assertFalse(s.isCompleted());
        assertTrue(s.isEnabled());
        assertEquals(OCCURRENCE, s.getLastRunAt());
        assertNull(s.getClaimedAt());
        verify(deviceCommandService, times(8)).sendRelayCommand(any(), anyLong(), any());
    }

    @Test
    void onceCompletionDisablesSchedule() {
        Scheduler s = scheduler(RepeatType.ONCE, OCCURRENCE, "0000");
        stubDue(s, OCCURRENCE);
        stubCommands(true, true);

        engine.pollAndExecute(OCCURRENCE);

        SchedulerExecutionHistory h = singleHistory();
        assertEquals(SchedulerExecutionHistory.Status.SUCCESS, h.getStatus());
        assertTrue(s.isCompleted());
        assertFalse(s.isEnabled());
        assertNull(s.getNextRunAt());
    }

    // ------------------------------------------------------------------
    // Failures / offline
    // ------------------------------------------------------------------

    @Test
    void allDevicesOfflineRecordsFailureButAdvancesRecurring() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1111");
        stubDue(s, OCCURRENCE);
        stubCommands(false, false);

        engine.pollAndExecute(OCCURRENCE);

        SchedulerExecutionHistory h = singleHistory();
        assertEquals(SchedulerExecutionHistory.Status.FAILED, h.getStatus());
        assertTrue(h.getFailureReason() != null && h.getFailureReason().contains("offline"));
        assertEquals(NEXT_DAY, s.getNextRunAt());
    }

    @Test
    void partialFailureRecordsPartialAndAdvances() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        stubDue(s, OCCURRENCE);
        when(deviceCommandService.sendRelayCommand(any(), eq(1L), any()))
                .thenReturn(ResponseEntity.ok(new ApiResponse<>(true, "ok", Map.of(
                        "deviceOnline", true, "sent", true, "acknowledged", true))));
        when(deviceCommandService.sendRelayCommand(any(), eq(2L), any()))
                .thenReturn(ResponseEntity.ok(new ApiResponse<>(true, "ok", Map.of(
                        "deviceOnline", false, "sent", false, "acknowledged", false))));

        engine.pollAndExecute(OCCURRENCE);

        SchedulerExecutionHistory h = singleHistory();
        assertEquals(SchedulerExecutionHistory.Status.PARTIAL, h.getStatus());
        assertEquals(NEXT_DAY, s.getNextRunAt());
    }

    @Test
    void unacknowledgedCommandIsNotSuccess() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        stubDue(s, OCCURRENCE);
        when(deviceCommandService.sendRelayCommand(any(), anyLong(), any()))
                .thenReturn(ResponseEntity.accepted().body(new ApiResponse<>(false, "no ack", Map.of(
                        "deviceOnline", true, "sent", true, "acknowledged", false))));

        engine.pollAndExecute(OCCURRENCE);

        SchedulerExecutionHistory h = singleHistory();
        assertEquals(SchedulerExecutionHistory.Status.FAILED, h.getStatus());
        assertEquals(NEXT_DAY, s.getNextRunAt());
    }

    // ------------------------------------------------------------------
    // Idempotency / claiming
    // ------------------------------------------------------------------

    @Test
    void nonClaimableSchedulerIsNotExecuted() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        when(schedulerRepository.findDue(OCCURRENCE)).thenReturn(List.of(s));
        when(schedulerRepository.findById(1L)).thenReturn(Optional.of(s));
        when(schedulerRepository.claim(anyLong(), any(), any())).thenReturn(0);

        engine.pollAndExecute(OCCURRENCE);

        verify(deviceCommandService, never()).sendRelayCommand(any(), anyLong(), any());
        verify(historyRepository, never()).save(any());
    }

    @Test
    void alreadyExecutedOccurrenceIsRepairedWithoutReexecution() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        when(schedulerRepository.findDue(OCCURRENCE)).thenReturn(List.of(s));
        when(schedulerRepository.findById(1L)).thenReturn(Optional.of(s));
        when(historyRepository.findBySchedulerIdAndOccurrenceAt(1L, OCCURRENCE))
                .thenReturn(Optional.of(new SchedulerExecutionHistory()));
        when(schedulerRepository.claim(anyLong(), any(), any())).thenReturn(1);

        engine.pollAndExecute(OCCURRENCE);

        verify(deviceCommandService, never()).sendRelayCommand(any(), anyLong(), any());
        verify(historyRepository, never()).save(any());
        assertEquals(NEXT_DAY, s.getNextRunAt());
        assertFalse(s.isCompleted());
    }

    @Test
    void interruptedPendingOccurrenceIsSkippedNotReexecuted() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        when(schedulerRepository.findDue(OCCURRENCE)).thenReturn(List.of(s));
        when(schedulerRepository.findById(1L)).thenReturn(Optional.of(s));
        SchedulerExecutionHistory pending = new SchedulerExecutionHistory();
        pending.setStatus(SchedulerExecutionHistory.Status.PENDING);
        when(historyRepository.findBySchedulerIdAndOccurrenceAt(1L, OCCURRENCE))
                .thenReturn(Optional.of(pending));

        engine.pollAndExecute(OCCURRENCE);

        verify(deviceCommandService, never()).sendRelayCommand(any(), anyLong(), any());
        assertEquals(NEXT_DAY, s.getNextRunAt());
        assertEquals(SchedulerExecutionHistory.Status.SKIPPED, pending.getStatus());
        assertNotNull(pending.getFailureReason());
        assertTrue(pending.getFailureReason().contains("not replayed"));
    }

    @Test
    void missedOccurrenceIsSkippedAndAdvances() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        Instant now = OCCURRENCE.plusSeconds(120); // 2 minutes late (threshold 60s)
        stubDue(s, now);
        stubCommands(true, true);

        engine.pollAndExecute(now);

        SchedulerExecutionHistory h = singleHistory();
        assertEquals(SchedulerExecutionHistory.Status.SKIPPED, h.getStatus());
        assertTrue(h.getFailureReason() != null && h.getFailureReason().contains("not replayed"));
        verify(deviceCommandService, never()).sendRelayCommand(any(), anyLong(), any());
        Instant next = s.getNextRunAt();
        assertNotNull(next);
        assertTrue(next.isAfter(now));
        assertEquals(NEXT_DAY, next);
    }

    @Test
    void accountDeletedAfterClaimDoesNotSendCommandsOrRecreateRows() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        stubDue(s, OCCURRENCE);
        stubCommands(true, true);
        // 1st call = claimForExecution lookup (exists), 2nd = post-claim lookup (deleted).
        when(schedulerRepository.findById(1L)).thenReturn(Optional.of(s), Optional.empty());

        engine.pollAndExecute(OCCURRENCE);

        verify(deviceCommandService, never()).sendRelayCommand(any(), anyLong(), any());
        verify(historyRepository, times(1)).save(any()); // only the PENDING claim row before deletion
        verify(schedulerRepository, never()).save(any());
    }

    @Test
    void accountDeletedDuringCommandDispatchDoesNotRecreateHistoryOrScheduler() {
        Scheduler s = scheduler(RepeatType.DAILY, OCCURRENCE, "1010");
        stubDue(s, OCCURRENCE);
        stubCommands(true, true);
        when(schedulerRepository.findById(1L))
                .thenReturn(Optional.of(s), Optional.of(s), Optional.empty());

        engine.pollAndExecute(OCCURRENCE);

        verify(historyRepository, times(1)).save(any()); // no finalize history write
        verify(schedulerRepository, never()).save(any());
    }
}