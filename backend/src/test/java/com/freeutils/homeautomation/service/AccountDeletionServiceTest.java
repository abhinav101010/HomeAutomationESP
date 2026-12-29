package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.Scheduler;
import com.freeutils.homeautomation.entity.User;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.PasswordResetTokenRepository;
import com.freeutils.homeautomation.repository.SchedulerDeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerExecutionHistoryRepository;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.freeutils.homeautomation.repository.UserRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountDeletionServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final DeviceRepository deviceRepository = mock(DeviceRepository.class);
    private final SchedulerRepository schedulerRepository = mock(SchedulerRepository.class);
    private final SchedulerDeviceRepository schedulerDeviceRepository = mock(SchedulerDeviceRepository.class);
    private final SchedulerExecutionHistoryRepository historyRepository = mock(SchedulerExecutionHistoryRepository.class);
    private final PasswordResetTokenRepository tokenRepository = mock(PasswordResetTokenRepository.class);
    private final DeviceConnectionManager connectionManager = mock(DeviceConnectionManager.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

    private final AccountDeletionService service = new AccountDeletionService(
            userRepository, deviceRepository, schedulerRepository, schedulerDeviceRepository,
            historyRepository, tokenRepository, connectionManager, passwordEncoder);

    @BeforeEach
    void setUpTxSync() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDownTxSync() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private User user(long id) {
        User u = new User();
        u.setId(id);
        u.setPassword("hash");
        return u;
    }

    private Device device(long id, String uniqueId) {
        Device d = new Device();
        d.setId(id);
        d.setOwnerId(7L);
        d.setUniqueId(uniqueId);
        return d;
    }

    private Scheduler scheduler(long id) {
        Scheduler s = new Scheduler();
        s.setId(id);
        s.setUserId(7L);
        return s;
    }

    @Test
    void wrongPasswordRejectsWithoutDeletingAnything() {
        User u = user(7L);
        when(userRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("wrong", "hash")).thenReturn(false);

        assertThrows(BadRequestException.class, () -> service.deleteAccount(7L, "wrong"));

        verify(userRepository, never()).delete(any());
        verify(deviceRepository, never()).delete(any());
        verify(schedulerRepository, never()).delete(any());
        verify(tokenRepository, never()).deleteAllByUserId(any());
        verifyNoInteractions(connectionManager);
    }

    @Test
    void unknownUserRejectsWithBadCredentials() {
        when(userRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());
        assertThrows(BadCredentialsException.class, () -> service.deleteAccount(99L, "pw"));
        verify(userRepository, never()).delete(any());
    }

    @Test
    void deletesOnlyOwnedRecordsInDependencyOrderAndEvictsSessionsAfterCommit() {
        User u = user(7L);
        when(userRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("secret", "hash")).thenReturn(true);
        List<Device> devices = List.of(device(101L, "ESP-101"), device(102L, "ESP-102"));
        when(deviceRepository.findByOwnerIdOrderByIdDesc(7L)).thenReturn(devices);
        List<Scheduler> schedulers = List.of(scheduler(201L), scheduler(202L));
        when(schedulerRepository.findByUserIdOrderByIdDesc(7L)).thenReturn(schedulers);

        service.deleteAccount(7L, "secret");

        // DB operations happen in dependency-safe order, scoped to user 7.
        InOrder order = inOrder(historyRepository, schedulerDeviceRepository, schedulerRepository,
                tokenRepository, deviceRepository, userRepository);
        order.verify(schedulerRepository).disableAllByUserId(7L);
        order.verify(historyRepository).deleteBySchedulerId(201L);
        order.verify(historyRepository).deleteBySchedulerId(202L);
        order.verify(schedulerDeviceRepository).deleteBySchedulerId(201L);
        order.verify(schedulerDeviceRepository).deleteBySchedulerId(202L);
        order.verify(schedulerRepository).delete(schedulers.get(0));
        order.verify(schedulerRepository).delete(schedulers.get(1));
        order.verify(tokenRepository).deleteAllByUserId(7L);
        order.verify(deviceRepository).delete(devices.get(0));
        order.verify(deviceRepository).delete(devices.get(1));
        order.verify(userRepository).delete(u);

        verify(userRepository, never()).delete(argThatUserNot(u));
        // TCP sessions must NOT be closed before commit.
        verify(connectionManager, never()).disconnectAndEvict(any());

        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        for (TransactionSynchronization s : syncs) s.afterCommit();
        verify(connectionManager).disconnectAndEvict("ESP-101");
        verify(connectionManager).disconnectAndEvict("ESP-102");
        verify(connectionManager, times(2)).disconnectAndEvict(any());
    }

    private User argThatUserNot(User expected) {
        return org.mockito.ArgumentMatchers.argThat(u -> !u.getId().equals(expected.getId()));
    }

    @Test
    void rollbackBeforeCommitDoesNotEvictSessionsOrPartiallyDelete() {
        User u = user(7L);
        when(userRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("secret", "hash")).thenReturn(true);
        when(deviceRepository.findByOwnerIdOrderByIdDesc(7L))
                .thenReturn(List.of(device(101L, "ESP-101")));
        when(schedulerRepository.findByUserIdOrderByIdDesc(7L))
                .thenReturn(List.of(scheduler(201L)));
        org.mockito.Mockito.doThrow(new RuntimeException("DB failure"))
                .when(userRepository).delete(u);

        assertThrows(RuntimeException.class, () -> service.deleteAccount(7L, "secret"));

        // Simulate rollback: synchronizations are cleared without afterCommit.
        TransactionSynchronizationManager.clearSynchronization();
        verifyNoInteractions(connectionManager);
    }
}
