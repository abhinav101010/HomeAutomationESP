package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.SchedulerRequest;
import com.freeutils.homeautomation.dto.SchedulerResponse;
import com.freeutils.homeautomation.dto.SchedulerReactivateRequest;
import com.freeutils.homeautomation.dto.SchedulerStatusRequest;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.Scheduler;
import com.freeutils.homeautomation.entity.SchedulerDevice;
import com.freeutils.homeautomation.entity.Scheduler.RepeatType;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerDeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerExecutionHistoryRepository;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class SchedulerServiceTest {

    private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private SchedulerRepository schedulerRepository;
    private SchedulerDeviceRepository schedulerDeviceRepository;
    private SchedulerExecutionHistoryRepository historyRepository;
    private DeviceRepository deviceRepository;
    private DeviceConnectionManager connectionManager;
    private SchedulerService service;

    @BeforeEach
    void setUp() {
        schedulerRepository = mock(SchedulerRepository.class);
        schedulerDeviceRepository = mock(SchedulerDeviceRepository.class);
        historyRepository = mock(SchedulerExecutionHistoryRepository.class);
        deviceRepository = mock(DeviceRepository.class);
        connectionManager = mock(DeviceConnectionManager.class);
        service = new SchedulerService(schedulerRepository, schedulerDeviceRepository, historyRepository,
                deviceRepository, connectionManager, new ObjectMapper());
    }

    private static Device device(long id, Long ownerId) {
        Device d = new Device();
        d.setId(id);
        d.setOwnerId(ownerId);
        d.setUniqueId("ESP" + id);
        d.setName("Dev" + id);
        d.setStatus("0000");
        return d;
    }

    private static SchedulerRequest onceRequest(String timezone, LocalDate date, LocalTime time, String relayStates) {
        SchedulerRequest r = new SchedulerRequest();
        r.setName("Once");
        r.setTime(time);
        r.setDate(date);
        r.setTimezone(timezone);
        r.setRepeatType(RepeatType.ONCE);
        r.setRelayStates(relayStates);
        r.setDeviceIds(List.of(1L));
        return r;
    }

    private static SchedulerRequest dailyRequest(String timezone, LocalTime time, String relayStates) {
        SchedulerRequest r = new SchedulerRequest();
        r.setName("Daily");
        r.setTime(time);
        r.setTimezone(timezone);
        r.setRepeatType(RepeatType.DAILY);
        r.setRelayStates(relayStates);
        r.setDeviceIds(List.of(1L));
        return r;
    }

    private static SchedulerRequest weeklyRequest(String timezone, LocalTime time, List<Integer> days, String relayStates) {
        SchedulerRequest r = new SchedulerRequest();
        r.setName("Weekly");
        r.setTime(time);
        r.setTimezone(timezone);
        r.setRepeatType(RepeatType.WEEKLY);
        r.setRepeatDays(days);
        r.setRelayStates(relayStates);
        r.setDeviceIds(List.of(1L));
        return r;
    }

    // ------------------------------------------------------------------
    // Recurrence (pure logic via public computeNextRunAtAfter)
    // ------------------------------------------------------------------

    private Scheduler sched(RepeatType type, LocalTime time, String timezone, String days) {
        Scheduler s = new Scheduler();
        s.setId(1L);
        s.setUserId(10L);
        s.setTime(time);
        s.setTimezone(timezone);
        s.setRepeatType(type);
        s.setRepeatDays(days);
        s.setRelayStates("0000");
        return s;
    }

    @Test
    void dailyAdvancesToNextDayWhenTimeAlreadyPassed() {
        Scheduler s = sched(RepeatType.DAILY, LocalTime.of(9, 0), "Asia/Kolkata", null);
        // after = 2026-01-01T15:30 IST (10:00Z) -> next 09:00 IST is next day
        Instant after = Instant.parse("2026-01-01T10:00:00Z"); // 15:30 IST
        Instant next = service.computeNextRunAtAfter(s, after);
        assertEquals(LocalDateTime.of(2026, 1, 2, 9, 0).atZone(KOLKATA).toInstant(), next);
    }

    @Test
    void dailyStaysSameDayWhenTimeInFuture() {
        Scheduler s = sched(RepeatType.DAILY, LocalTime.of(9, 0), "Asia/Kolkata", null);
        Instant after = Instant.parse("2026-01-01T00:00:00Z"); // 05:30 IST, before 09:00 IST
        Instant next = service.computeNextRunAtAfter(s, after);
        assertEquals(LocalDateTime.of(2026, 1, 1, 9, 0).atZone(KOLKATA).toInstant(), next);
    }

    @Test
    void weeklyHonoursSelectedWeekdays() {
        Scheduler s = sched(RepeatType.WEEKLY, LocalTime.of(9, 0), "Asia/Kolkata", "1,3,5"); // Mon,Wed,Fri
        // Monday 2026-01-05 00:00Z = 05:30 IST; next Mon 09:00 IST is same day (future)
        Instant after = Instant.parse("2026-01-05T00:00:00Z");
        Instant next = service.computeNextRunAtAfter(s, after);
        assertEquals(LocalDateTime.of(2026, 1, 5, 9, 0).atZone(KOLKATA).toInstant(), next);

        // Later Monday -> skip to Wednesday 2026-01-07
        Instant after2 = Instant.parse("2026-01-05T05:00:00Z"); // 10:30 IST, after 09:00 IST Monday
        Instant next2 = service.computeNextRunAtAfter(s, after2);
        assertEquals(LocalDateTime.of(2026, 1, 7, 9, 0).atZone(KOLKATA).toInstant(), next2);
    }

    @Test
    void customWeekdaysAdvanceCorrectly() {
        Scheduler s = sched(RepeatType.CUSTOM, LocalTime.of(20, 0), "UTC", "2,4"); // Tue,Thu
        // 2026-01-06 is Tuesday. after = Tue 2026-01-06T10:00Z (after 20:00Z? no)
        Instant after = Instant.parse("2026-01-06T00:00:00Z"); // Tue 2026-01-06 00:00 UTC
        Instant next = service.computeNextRunAtAfter(s, after);
        assertEquals(LocalDateTime.of(2026, 1, 6, 20, 0).atZone(ZoneId.of("UTC")).toInstant(), next);

        // After Thursday 20:00Z -> next is Tuesday 2026-01-13
        Instant after2 = Instant.parse("2026-01-08T21:00:00Z"); // Thu 2026-01-08 21:00Z (after 20:00Z Thu)
        Instant next2 = service.computeNextRunAtAfter(s, after2);
        assertEquals(LocalDateTime.of(2026, 1, 13, 20, 0).atZone(ZoneId.of("UTC")).toInstant(), next2);
    }

    @Test
    void dailyHandlesDstSpringForwardGap() {
        // 2026-03-08 NY springs forward 02:00->03:00. 02:30 does not exist -> 03:30 EDT.
        Scheduler s = sched(RepeatType.DAILY, LocalTime.of(2, 30), "America/New_York", null);
        Instant after = Instant.parse("2026-03-08T01:00:00-05:00"); // 01:00 EST
        Instant next = service.computeNextRunAtAfter(s, after);
        // Expect 03:30 EDT on 2026-03-08
        assertEquals(LocalDateTime.of(2026, 3, 8, 3, 30).atZone(NEW_YORK).toInstant(), next);
    }

    @Test
    void dailyHandlesDstFallBackOverlapWithoutThrowing() {
        // 2026-11-01 NY fall back; 01:30 occurs twice. Just assert a valid future instant.
        Scheduler s = sched(RepeatType.DAILY, LocalTime.of(1, 30), "America/New_York", null);
        Instant after = Instant.parse("2026-11-01T00:30:00-04:00"); // before fall back
        Instant next = service.computeNextRunAtAfter(s, after);
        assertNotNull(next);
        assertTrue(next.isAfter(after));
    }

    // ------------------------------------------------------------------
    // Validation & ownership
    // ------------------------------------------------------------------

    @Test
    void createRejectsWhenNoDevices() {
        SchedulerRequest req = dailyRequest("Asia/Kolkata", LocalTime.of(9, 0), "0000");
        req.setDeviceIds(List.of());
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.createWithDevices(10L, req, List.of()));
        assertTrue(ex.getMessage().contains("At least one device"));
    }

    @Test
    void createRejectsDeviceNotOwned() {
        when(deviceRepository.findByIdInAndOwnerId(anyList(), eq(10L)))
                .thenReturn(java.util.List.of(device(1L, 10L))); // only 1 of 2 owned
        SchedulerRequest req = dailyRequest("Asia/Kolkata", LocalTime.of(9, 0), "0000");
        req.setDeviceIds(List.of(1L, 2L));
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.createWithDevices(10L, req, List.of(1L, 2L)));
        assertTrue(ex.getMessage().contains("do not belong to you"));
    }

    @Test
    void createRejectsInvalidRelayStates() {
        SchedulerRequest req = dailyRequest("Asia/Kolkata", LocalTime.of(9, 0), "0123");
        assertThrows(BadRequestException.class,
                () -> service.createWithDevices(10L, req, List.of(1L)));
    }

    @Test
    void createRejectsWeeklyWithoutDays() {
        SchedulerRequest req = weeklyRequest("Asia/Kolkata", LocalTime.of(9, 0), List.of(), "0000");
        req.setDeviceIds(List.of(1L));
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.createWithDevices(10L, req, List.of(1L)));
        assertTrue(ex.getMessage().contains("At least one repeat day"));
    }

    @Test
    void createRejectsInvalidTimezone() {
        SchedulerRequest req = dailyRequest("Not/AZone", LocalTime.of(9, 0), "0000");
        req.setDeviceIds(List.of(1L));
        assertThrows(BadRequestException.class,
                () -> service.createWithDevices(10L, req, List.of(1L)));
    }

    @Test
    void createRejectsPastOnceSchedule() {
        when(deviceRepository.findByIdInAndOwnerId(anyList(), eq(10L))).thenReturn(List.of(device(1L, 10L)));
        SchedulerRequest req = onceRequest("Asia/Kolkata",
                LocalDate.now().minusDays(1), LocalTime.now(), "0000");
        req.setDeviceIds(List.of(1L));
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.createWithDevices(10L, req, List.of(1L)));
        assertTrue(ex.getMessage().contains("future"));
    }

    @Test
    void createOnceInFuturePersistsWithNextRunAt() {
        Device d = device(1L, 10L);
        when(deviceRepository.findByIdInAndOwnerId(anyList(), eq(10L))).thenReturn(List.of(d));
        when(schedulerRepository.save(any(Scheduler.class))).thenAnswer(inv -> {
            Scheduler s = inv.getArgument(0);
            if (s.getId() == null) s.setId(42L);
            return s;
        });
        SchedulerRequest req = onceRequest("Asia/Kolkata",
                LocalDate.now().plusDays(1), LocalTime.of(9, 0), "1010");
        SchedulerResponse resp = service.createWithDevices(10L, req, List.of(1L));

        assertNotNull(resp.getId());
        assertEquals(RepeatType.ONCE, resp.getRepeatType());
        assertEquals("1010", resp.getRelayStates());
        assertNotNull(resp.getNextRunAt());
        assertTrue(resp.getNextRunAt().isAfter(Instant.now()));
        verify(schedulerRepository).save(any(Scheduler.class));
        verify(schedulerDeviceRepository, times(1)).save(any(SchedulerDevice.class));
    }

    // ------------------------------------------------------------------
    // Enable / deactivate / reactivate
    // ------------------------------------------------------------------

    @Test
    void enableCompletedOnceReactivatesForNextOccurrence() {
        Scheduler s = new Scheduler();
        s.setId(5L);
        s.setUserId(10L);
        s.setRepeatType(RepeatType.ONCE);
        s.setTime(LocalTime.of(8, 0));
        s.setTimezone("Asia/Kolkata");
        s.setCompleted(true);
        s.setEnabled(false);
        s.setNextRunAt(Instant.now().minusSeconds(1000)); // past execution
        when(schedulerRepository.findByIdAndUserId(5L, 10L)).thenReturn(java.util.Optional.of(s));

        SchedulerStatusRequest req = new SchedulerStatusRequest();
        req.setEnabled(true);
        SchedulerResponse resp = service.setEnabled(10L, 5L, req);
        assertTrue(resp.isEnabled());
        assertFalse(resp.isCompleted());
        assertNotNull(resp.getNextRunAt());
        assertTrue(resp.getNextRunAt().isAfter(Instant.now()));
    }

    @Test
    void enableRecurringWithPastNextRunRecomputes() {
        Scheduler s = new Scheduler();
        s.setId(6L);
        s.setUserId(10L);
        s.setRepeatType(RepeatType.DAILY);
        s.setTime(LocalTime.of(9, 0));
        s.setTimezone("Asia/Kolkata");
        s.setNextRunAt(Instant.now().minusSeconds(1000)); // past
        when(schedulerRepository.findByIdAndUserId(6L, 10L)).thenReturn(java.util.Optional.of(s));

        SchedulerStatusRequest req = new SchedulerStatusRequest();
        req.setEnabled(true);
        SchedulerResponse resp = service.setEnabled(10L, 6L, req);
        assertTrue(resp.isEnabled());
        assertNotNull(resp.getNextRunAt());
        assertTrue(resp.getNextRunAt().isAfter(Instant.now()));
    }

    @Test
    void reactivateOnlyOnce() {
        Scheduler s = new Scheduler();
        s.setId(7L);
        s.setUserId(10L);
        s.setRepeatType(RepeatType.DAILY);
        when(schedulerRepository.findByIdAndUserId(7L, 10L)).thenReturn(java.util.Optional.of(s));

        SchedulerReactivateRequest req = new SchedulerReactivateRequest();
        req.setDate(LocalDate.now().plusDays(1));
        req.setTime(LocalTime.of(9, 0));
        req.setTimezone("Asia/Kolkata");
        assertThrows(BadRequestException.class,
                () -> service.reactivate(10L, 7L, req));
    }

    @Test
    void reactivateOnceSetsNewFutureOccurrence() {
        Scheduler s = new Scheduler();
        s.setId(8L);
        s.setUserId(10L);
        s.setRepeatType(RepeatType.ONCE);
        s.setCompleted(true);
        s.setEnabled(false);
        s.setNextRunAt(Instant.now().minusSeconds(1000));
        when(schedulerRepository.findByIdAndUserId(8L, 10L)).thenReturn(java.util.Optional.of(s));

        SchedulerReactivateRequest req = new SchedulerReactivateRequest();
        req.setDate(LocalDate.now().plusDays(2));
        req.setTime(LocalTime.of(18, 30));
        req.setTimezone("Asia/Kolkata");
        SchedulerResponse resp = service.reactivate(10L, 8L, req);

        assertFalse(resp.isCompleted());
        assertTrue(resp.isEnabled());
        assertNotNull(resp.getNextRunAt());
        assertTrue(resp.getNextRunAt().isAfter(Instant.now()));
    }

    @Test
    void reactivatePastTimeRejected() {
        Scheduler s = new Scheduler();
        s.setId(9L);
        s.setUserId(10L);
        s.setRepeatType(RepeatType.ONCE);
        when(schedulerRepository.findByIdAndUserId(9L, 10L)).thenReturn(java.util.Optional.of(s));

        SchedulerReactivateRequest req = new SchedulerReactivateRequest();
        req.setDate(LocalDate.now().minusDays(1));
        req.setTime(LocalTime.of(1, 0));
        req.setTimezone("Asia/Kolkata");
        assertThrows(BadRequestException.class,
                () -> service.reactivate(10L, 9L, req));
    }

    @Test
    void getReturnsNotFoundForOtherUsersScheduler() {
        when(schedulerRepository.findByIdAndUserId(99L, 10L)).thenReturn(java.util.Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.get(10L, 99L));
    }

    @Test
    void updateRebuildsDeviceLinks() {
        Scheduler s = new Scheduler();
        s.setId(11L);
        s.setUserId(10L);
        s.setRepeatType(RepeatType.DAILY);
        s.setTime(LocalTime.of(9, 0));
        s.setTimezone("Asia/Kolkata");
        s.setRelayStates("0000");
        when(schedulerRepository.findByIdAndUserId(11L, 10L)).thenReturn(java.util.Optional.of(s));
        when(deviceRepository.findByIdInAndOwnerId(anyList(), eq(10L)))
                .thenReturn(List.of(device(1L, 10L), device(2L, 10L)));

        SchedulerRequest req = dailyRequest("Asia/Kolkata", LocalTime.of(10, 30), "1111");
        req.setDeviceIds(List.of(1L, 2L));
        SchedulerResponse resp = service.update(10L, 11L, req, List.of(1L, 2L));

        assertEquals(LocalTime.of(10, 30), resp.getTime());
        assertEquals("1111", resp.getRelayStates());
        verify(schedulerDeviceRepository).deleteBySchedulerId(11L);
        verify(schedulerDeviceRepository, times(2)).save(any(SchedulerDevice.class));
    }

    @Test
    void deleteRemovesHistoryDevicesAndSchedulerIncludingCompleted() {
        // A completed (inactive) one-time schedule must still be deletable.
        Scheduler s = new Scheduler();
        s.setId(9L);
        s.setUserId(10L);
        s.setRepeatType(RepeatType.ONCE);
        s.setCompleted(true);
        s.setEnabled(false);
        s.setNextRunAt(null);
        when(schedulerRepository.findByIdAndUserId(9L, 10L)).thenReturn(java.util.Optional.of(s));

        service.delete(10L, 9L);

        // Execution history for the schedule is removed first (FK-safe), then devices,
        // then the scheduler itself. Ownership is enforced by loadOwned.
        verify(historyRepository).deleteBySchedulerId(9L);
        verify(schedulerDeviceRepository).deleteBySchedulerId(9L);
        verify(schedulerRepository).delete(s);
    }

    @Test
    void deleteRejectsAnotherUsersScheduler() {
        when(schedulerRepository.findByIdAndUserId(9L, 10L))
                .thenReturn(java.util.Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.delete(10L, 9L));
        verify(schedulerRepository, never()).delete(any(Scheduler.class));
    }

}
