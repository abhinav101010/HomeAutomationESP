package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.PasswordResetToken;
import com.freeutils.homeautomation.entity.Scheduler;
import com.freeutils.homeautomation.entity.SchedulerDevice;
import com.freeutils.homeautomation.entity.SchedulerExecutionHistory;
import com.freeutils.homeautomation.entity.User;
import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.PasswordResetTokenRepository;
import com.freeutils.homeautomation.repository.SchedulerDeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerExecutionHistoryRepository;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.freeutils.homeautomation.repository.UserRepository;
import com.freeutils.homeautomation.security.JwtAuthenticationFilter;
import com.freeutils.homeautomation.security.JwtService;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import io.netty.channel.embedded.EmbeddedChannel;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalTime;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end database verification on isolated in-memory H2 (never touches MySQL/prod).
 * Exercises real FK constraints, Hibernate flush ordering and commit/rollback behavior.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:account_deletion_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "app.tcp.enabled=false",
        "app.scheduler.enabled=false",
        "app.gmail.api.enabled=false",
        "app.jwt.secret=integration-test-only-jwt-secret-key-with-more-than-32-bytes"
})
class AccountDeletionIntegrationTest {

    private static final String RAW_PASSWORD = "MySecretPass123!";
    private static final AtomicLong SEQ = new AtomicLong(1000);

    @Autowired private AccountDeletionService deletionService;
    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private DeviceRepository deviceRepository;
    @Autowired private SchedulerRepository schedulerRepository;
    @Autowired private SchedulerDeviceRepository schedulerDeviceRepository;
    @Autowired private SchedulerExecutionHistoryRepository historyRepository;
    @Autowired private PasswordResetTokenRepository tokenRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private DeviceConnectionManager connectionManager;
    @Autowired private JwtAuthenticationFilter jwtFilter;
    @Autowired private JwtService jwtService;
    @Autowired private PlatformTransactionManager txManager;
    @Autowired private EntityManager entityManager;

    private TransactionTemplate tx() {
        return new TransactionTemplate(txManager);
    }

    private User newUser() {
        long n = SEQ.incrementAndGet();
        User u = new User();
        u.setName("User " + n);
        u.setPhone("91" + String.format("%08d", n));
        u.setEmail("user" + n + "@example.com");
        u.setPassword(passwordEncoder.encode(RAW_PASSWORD));
        u.setDevices("");
        return userRepository.save(u);
    }

    private Device newDevice(long ownerId, String uniqueId) {
        Device d = new Device();
        d.setName("Device " + uniqueId);
        d.setUniqueId(uniqueId);
        d.setSsid("TestWifi");
        d.setWifiPassword("wifi-secret");
        d.setOwnerId(ownerId);
        d.setStatus("0000");
        d.setDeviceKeyHash(passwordEncoder.encode("dev-key-" + uniqueId));
        d.setHttpDeviceKeyHash(passwordEncoder.encode("http-key-" + uniqueId));
        return deviceRepository.save(d);
    }

    private Scheduler newScheduler(long userId, String name, Long deviceId) {
        Scheduler s = new Scheduler();
        s.setUserId(userId);
        s.setName(name);
        s.setTime(LocalTime.of(8, 30));
        s.setTimezone("Asia/Kolkata");
        s.setRepeatType(Scheduler.RepeatType.DAILY);
        s.setRelayStates("1010");
        s.setEnabled(true);
        s.setCompleted(false);
        s.setNextRunAt(Instant.now().plusSeconds(3600));
        s = schedulerRepository.save(s);

        if (deviceId != null) {
            SchedulerDevice link = new SchedulerDevice();
            link.setScheduler(s);
            link.setDeviceId(deviceId);
            schedulerDeviceRepository.save(link);
        }

        SchedulerExecutionHistory h = new SchedulerExecutionHistory();
        h.setScheduler(s);
        h.setOccurrenceAt(Instant.now().minusSeconds(3600));
        h.setExecutedAt(Instant.now().minusSeconds(3590));
        h.setStatus(SchedulerExecutionHistory.Status.SUCCESS);
        h.setDeviceResults("[{\"deviceId\":" + deviceId + ",\"status\":\"SUCCESS\"}]");
        historyRepository.save(h);
        return s;
    }

    private void newResetToken(User user) {
        PasswordResetToken t = new PasswordResetToken();
        t.setUser(user);
        t.setTokenHash("hash-" + user.getId() + "-" + SEQ.incrementAndGet() + "abcdefghijklmnopqrstuvwxyz0123456789abcdef");
        t.setExpiresAt(Instant.now().plusSeconds(1800));
        t.setCreatedAt(Instant.now());
        tokenRepository.save(t);
    }

    private long countTokens(long userId) {
        return tx().execute(status -> entityManager.createQuery(
                "select count(t) from PasswordResetToken t where t.user.id = :uid", Long.class)
                .setParameter("uid", userId)
                .getSingleResult());
    }

    private long countLinksByDevice(long deviceId) {
        return tx().execute(status -> entityManager.createQuery(
                "select count(sd) from SchedulerDevice sd where sd.deviceId = :did", Long.class)
                .setParameter("did", deviceId)
                .getSingleResult());
    }

    @Test
    void deletesOnlyTargetUsersDataInDependencyOrderAndDisconnectsSessions() throws Exception {
        User userA = tx().execute(s -> newUser());
        User userB = tx().execute(s -> newUser());

        Device a1 = tx().execute(s -> newDevice(userA.getId(), "ESP-DEL-A1-" + SEQ.incrementAndGet()));
        Device a2 = tx().execute(s -> newDevice(userA.getId(), "ESP-DEL-A2-" + SEQ.incrementAndGet()));
        Device b1 = tx().execute(s -> newDevice(userB.getId(), "ESP-DEL-B1-" + SEQ.incrementAndGet()));

        final long uidA = userA.getId();
        final long uidB = userB.getId();
        final long didA1 = a1.getId();
        final long didA2 = a2.getId();
        final long didB1 = b1.getId();

        Scheduler sa1 = tx().execute(s -> newScheduler(uidA, "A schedule 1", didA1));
        tx().execute(s -> newScheduler(uidA, "A schedule 2", didA2));
        Scheduler sb1 = tx().execute(s -> newScheduler(uidB, "B schedule", didB1));

        tx().executeWithoutResult(s -> {
            User ua = userRepository.findById(uidA).orElseThrow();
            User ub = userRepository.findById(uidB).orElseThrow();
            newResetToken(ua);
            newResetToken(ua);
            newResetToken(ub);
        });

        EmbeddedChannel chA = new EmbeddedChannel();
        EmbeddedChannel chB = new EmbeddedChannel();
        connectionManager.registerAuthenticated(a1.getUniqueId(), chA);
        connectionManager.registerAuthenticated(b1.getUniqueId(), chB);

        // Issue JWT before deletion and verify it authenticates while user exists.
        String token = authService.login(loginReq(userA.getPhone())).getToken();
        assertTrue(authenticateWith(token));

        deletionService.deleteAccount(uidA, RAW_PASSWORD);

        // User A + all associated rows gone.
        assertFalse(userRepository.findById(uidA).isPresent());
        assertTrue(deviceRepository.findByOwnerIdOrderByIdDesc(uidA).isEmpty());
        assertTrue(schedulerRepository.findByUserIdOrderByIdDesc(uidA).isEmpty());
        assertEquals(0L, countTokens(uidA));
        assertEquals(0L, countLinksByDevice(didA1));
        assertEquals(0L, countLinksByDevice(didA2));
        assertTrue(historyRepository.findBySchedulerIdOrderByIdDesc(sa1.getId()).isEmpty());
        assertTrue(deviceRepository.findByUniqueId(a1.getUniqueId()).isEmpty());
        assertTrue(deviceRepository.findByUniqueId(a2.getUniqueId()).isEmpty());

        // User B and all of user B's data completely untouched.
        assertTrue(userRepository.findById(uidB).isPresent());
        assertEquals(1, deviceRepository.findByOwnerIdOrderByIdDesc(uidB).size());
        assertEquals(1, schedulerRepository.findByUserIdOrderByIdDesc(uidB).size());
        assertEquals(1L, countTokens(uidB));
        assertEquals(1L, countLinksByDevice(didB1));
        assertEquals(1, historyRepository.findBySchedulerIdOrderByIdDesc(sb1.getId()).size());

        // Active TCP session for deleted device evicted & closed; other user's session untouched.
        assertNull(connectionManager.getSession(a1.getUniqueId()));
        assertFalse(chA.isOpen());
        assertNotNull(connectionManager.getSession(b1.getUniqueId()));
        assertTrue(chB.isOpen());

        // Previously issued JWT no longer authenticates.
        SecurityContextHolder.clearContext();
        assertFalse(authenticateWith(token));
        SecurityContextHolder.clearContext();
    }

    @Test
    void wrongPasswordLeavesDatabaseCompletelyUnchanged() {
        User user = tx().execute(s -> newUser());
        long uid = user.getId();
        Device d = tx().execute(s -> newDevice(uid, "ESP-DEL-KEEP-" + SEQ.incrementAndGet()));
        Scheduler sched = tx().execute(s -> newScheduler(uid, "Keep me", d.getId()));
        tx().executeWithoutResult(s -> newResetToken(userRepository.findById(uid).orElseThrow()));

        assertThrows(BadRequestException.class, () -> deletionService.deleteAccount(uid, "WrongPassword999"));

        assertTrue(userRepository.findById(uid).isPresent());
        assertEquals(1, deviceRepository.findByOwnerIdOrderByIdDesc(uid).size());
        assertEquals(1, schedulerRepository.findByUserIdOrderByIdDesc(uid).size());
        assertEquals(1, historyRepository.findBySchedulerIdOrderByIdDesc(sched.getId()).size());
        assertEquals(1L, countTokens(uid));
        assertTrue(deviceRepository.findByUniqueId(d.getUniqueId()).isPresent());
    }

    @Test
    void concurrentDuplicateDeletionRequestsAreSafe() throws Exception {
        User user = tx().execute(s -> newUser());
        long uid = user.getId();
        Device d = tx().execute(s -> newDevice(uid, "ESP-DEL-CONC-" + SEQ.incrementAndGet()));
        tx().execute(s -> newScheduler(uid, "Concurrent schedule", d.getId()));
        tx().executeWithoutResult(s -> newResetToken(userRepository.findById(uid).orElseThrow()));

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.List<Object> outcomes = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        for (int i = 0; i < 2; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    deletionService.deleteAccount(uid, RAW_PASSWORD);
                    outcomes.add("OK");
                } catch (Throwable t) {
                    outcomes.add(t);
                }
            });
        }
        assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS));

        assertEquals(2, outcomes.size());
        long okCount = outcomes.stream().filter(o -> "OK".equals(o)).count();
        assertEquals(1L, okCount, "Exactly one concurrent deletion should commit: " + outcomes);
        for (Object o : outcomes) {
            if (o instanceof Throwable t) {
                assertTrue(t instanceof org.springframework.security.authentication.BadCredentialsException
                                || t instanceof BadRequestException,
                        "Unexpected error from duplicate deletion: " + t);
            }
        }
        assertFalse(userRepository.findById(uid).isPresent());
        assertTrue(deviceRepository.findByOwnerIdOrderByIdDesc(uid).isEmpty());
        assertTrue(schedulerRepository.findByUserIdOrderByIdDesc(uid).isEmpty());
        assertEquals(0L, countTokens(uid));
    }

    private com.freeutils.homeautomation.dto.LoginRequest loginReq(String phone) {
        com.freeutils.homeautomation.dto.LoginRequest r = new com.freeutils.homeautomation.dto.LoginRequest();
        r.setPhone(phone);
        r.setPassword(RAW_PASSWORD);
        return r;
    }

    private boolean authenticateWith(String token) throws Exception {
        SecurityContextHolder.clearContext();
        MockHttpServletRequest request = new MockHttpServletRequest("DELETE", "/api/auth/account");
        request.addHeader("Authorization", "Bearer " + token);
        jwtFilter.doFilter(request, new MockHttpServletResponse(), (req, res) -> { });
        return SecurityContextHolder.getContext().getAuthentication() != null;
    }
}
