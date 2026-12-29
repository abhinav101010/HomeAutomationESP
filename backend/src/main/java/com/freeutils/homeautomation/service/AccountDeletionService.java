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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Permanently deletes an authenticated user and all user-owned records.
 *
 * <p>Deletion runs in a single DB transaction. Active TCP device sessions are
 * closed only after the transaction commits successfully, so a reconnect cannot
 * re-authenticate against deleted device rows.
 */
@Service
public class AccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);

    private final UserRepository userRepository;
    private final DeviceRepository deviceRepository;
    private final SchedulerRepository schedulerRepository;
    private final SchedulerDeviceRepository schedulerDeviceRepository;
    private final SchedulerExecutionHistoryRepository historyRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final DeviceConnectionManager connectionManager;
    private final PasswordEncoder passwordEncoder;

    public AccountDeletionService(UserRepository userRepository,
                                  DeviceRepository deviceRepository,
                                  SchedulerRepository schedulerRepository,
                                  SchedulerDeviceRepository schedulerDeviceRepository,
                                  SchedulerExecutionHistoryRepository historyRepository,
                                  PasswordResetTokenRepository passwordResetTokenRepository,
                                  DeviceConnectionManager connectionManager,
                                  PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.deviceRepository = deviceRepository;
        this.schedulerRepository = schedulerRepository;
        this.schedulerDeviceRepository = schedulerDeviceRepository;
        this.historyRepository = historyRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.connectionManager = connectionManager;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public void deleteAccount(Long userId, String currentPassword) {
        if (currentPassword == null || currentPassword.isBlank()) {
            throw new BadRequestException("Current password is required");
        }

        // Pessimistic lock on the user row serializes concurrent deletion requests:
        // a second concurrent request waits for commit and then finds no user.
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            // Do not reveal whether the account still exists beyond normal auth semantics.
            throw new BadRequestException("Current password is incorrect");
        }

        List<Device> devices = deviceRepository.findByOwnerIdOrderByIdDesc(userId);
        List<String> deviceUniqueIds = new ArrayList<>();
        List<Long> deviceIds = new ArrayList<>();
        for (Device d : devices) {
            if (d.getUniqueId() != null) {
                deviceUniqueIds.add(d.getUniqueId());
            }
            if (d.getId() != null) {
                deviceIds.add(d.getId());
            }
        }

        // Disable all user schedules first so a concurrent poll/claim cannot treat them
        // as executable while deletion is in progress.
        schedulerRepository.disableAllByUserId(userId);

        List<Scheduler> schedulers = schedulerRepository.findByUserIdOrderByIdDesc(userId);
        // Phase 1: remove all execution history for this user's schedulers.
        for (Scheduler s : schedulers) {
            historyRepository.deleteBySchedulerId(s.getId());
        }
        // Phase 2: remove all scheduler-to-device links for this user's schedulers.
        for (Scheduler s : schedulers) {
            schedulerDeviceRepository.deleteBySchedulerId(s.getId());
        }
        // Phase 3: remove the scheduler rows themselves.
        for (Scheduler s : schedulers) {
            schedulerRepository.delete(s);
        }

        // Defensive cleanup for any scheduler-device links pointing at this user's devices.
        for (Long deviceId : deviceIds) {
            schedulerDeviceRepository.deleteByDeviceId(deviceId);
        }

        // Invalidate and remove password reset tokens.
        passwordResetTokenRepository.deleteAllByUserId(userId);

        // Remove device records (ownership is authoritative in hae_devices.d_owner).
        for (Device d : devices) {
            // Ensure no device credential/hash remains. Row is deleted below anyway.
            d.setDeviceKeyHash(null);
            d.setHttpDeviceKeyHash(null);
            deviceRepository.delete(d);
        }

        // Finally remove the user account.
        userRepository.delete(user);

        // Close active TCP sessions only after successful commit. Post-commit reconnects
        // fail authentication because the device rows no longer exist.
        if (!deviceUniqueIds.isEmpty()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    for (String uniqueId : deviceUniqueIds) {
                        try {
                            connectionManager.disconnectAndEvict(uniqueId);
                        } catch (Exception e) {
                            log.warn("Failed to evict TCP session during account deletion for deviceId={}", uniqueId);
                        }
                    }
                }
            });
        } else {
            // No active TX synchronization (should not happen in normal Spring TX) - best effort.
            for (String uniqueId : deviceUniqueIds) {
                try {
                    connectionManager.disconnectAndEvict(uniqueId);
                } catch (Exception ignored) {
                    // best effort
                }
            }
        }

        log.info("Account deleted userId={} devices={} schedulers={}", userId, deviceIds.size(), schedulers.size());
    }
}
