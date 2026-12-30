package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.entity.PasswordResetToken;
import com.freeutils.homeautomation.entity.Scheduler;
import com.freeutils.homeautomation.entity.User;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.PasswordResetTokenRepository;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.freeutils.homeautomation.repository.UserRepository;
import com.freeutils.homeautomation.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.LocalTime;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the exact public-webpage flow through the real Spring Security filter chain
 * on an isolated in-memory H2 database (login by email -> JWT -> DELETE /api/auth/account).
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:web_flow_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "app.tcp.enabled=false",
        "app.scheduler.enabled=false",
        "app.gmail.api.enabled=false",
        "app.jwt.secret=web-flow-only-jwt-secret-key-with-more-than-32-bytes"
})
@AutoConfigureMockMvc
class PublicDeleteAccountWebFlowTest {

    private static final String ORIGIN = "https://privacypolicies.freeutils.store";
    private static final String RAW_PASSWORD = "WebFlowPass123!";
    private static final AtomicLong SEQ = new AtomicLong(7000);

    @Autowired private MockMvc mockMvc;
    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private DeviceRepository deviceRepository;
    @Autowired private SchedulerRepository schedulerRepository;
    @Autowired private PasswordResetTokenRepository tokenRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Value("${app.jwt.secret}") private String jwtSecret;

    private User registerUser() {
        long n = SEQ.incrementAndGet();
        com.freeutils.homeautomation.dto.RegisterRequest r = new com.freeutils.homeautomation.dto.RegisterRequest();
        r.setName("Web User " + n);
        r.setPhone("96" + String.format("%08d", n));
        r.setEmail("web" + n + "@example.com");
        r.setPassword(RAW_PASSWORD);
        authService.register(r);
        return userRepository.findByEmailIgnoreCase(r.getEmail()).orElseThrow();
    }

    private void addAssociatedData(User user) {
        Device d = new Device();
        d.setName("Light");
        d.setUniqueId("ESP-WEB-" + user.getId() + "-" + SEQ.incrementAndGet());
        d.setSsid("Wifi");
        d.setWifiPassword("wifi-secret");
        d.setOwnerId(user.getId());
        d.setStatus("0000");
        d.setDeviceKeyHash(passwordEncoder.encode("device-key"));
        d.setHttpDeviceKeyHash(passwordEncoder.encode("http-key"));
        deviceRepository.save(d);

        Scheduler s = new Scheduler();
        s.setUserId(user.getId());
        s.setName("Evening lights");
        s.setTime(LocalTime.of(18, 0));
        s.setTimezone("Asia/Kolkata");
        s.setRepeatType(Scheduler.RepeatType.DAILY);
        s.setRelayStates("1000");
        s.setEnabled(true);
        s.setCompleted(false);
        s.setNextRunAt(Instant.now().plusSeconds(3600));
        schedulerRepository.save(s);

        PasswordResetToken t = new PasswordResetToken();
        t.setUser(user);
        t.setTokenHash("hash-web-" + user.getId() + "-" + SEQ.incrementAndGet() + "abcdefghijklmnopqrstuvwxyz0123456789");
        t.setExpiresAt(Instant.now().plusSeconds(1800));
        t.setCreatedAt(Instant.now());
        tokenRepository.save(t);
    }

    private String login(String identifier, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + identifier + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode node =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
        return node.path("data").path("token").asText();
    }

    @Test
    void emailLoginJwtAndPasswordDeleteAccountAndLeaveOtherUsersUntouched() throws Exception {
        User userA = registerUser();
        User userB = registerUser();
        addAssociatedData(userA);
        addAssociatedData(userB);

        String token = login(userA.getEmail().toUpperCase(), RAW_PASSWORD);

        mockMvc.perform(delete("/api/auth/account")
                        .header("Origin", ORIGIN)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + RAW_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message")
                        .value("Your account and associated data have been permanently deleted."));

        assertFalse(userRepository.findById(userA.getId()).isPresent());
        assertTrue(deviceRepository.findByOwnerIdOrderByIdDesc(userA.getId()).isEmpty());
        assertTrue(schedulerRepository.findByUserIdOrderByIdDesc(userA.getId()).isEmpty());
        assertTrue(tokenRepository.findAll().stream().noneMatch(t -> t.getUser().getId().equals(userA.getId())));

        // Other user untouched.
        assertTrue(userRepository.findById(userB.getId()).isPresent());
        assertEquals(1, deviceRepository.findByOwnerIdOrderByIdDesc(userB.getId()).size());
        assertEquals(1, schedulerRepository.findByUserIdOrderByIdDesc(userB.getId()).size());
        assertTrue(tokenRepository.findAll().stream().anyMatch(t -> t.getUser().getId().equals(userB.getId())));

        // Deleted user can no longer sign in; same generic message for unknown account.
        mockMvc.perform(post("/api/auth/login")
                        .header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + userA.getEmail() + "\",\"password\":\"" + RAW_PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid phone number or password"));
    }

    @Test
    void wrongPasswordUnknownAccountAndUnauthenticatedDeleteAreRejectedGenerically() throws Exception {
        User user = registerUser();
        addAssociatedData(user);

        mockMvc.perform(post("/api/auth/login")
                        .header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + user.getPhone() + "\",\"password\":\"WrongPassword999\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid phone number or password"));

        mockMvc.perform(post("/api/auth/login")
                        .header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"nobody@example.com\",\"password\":\"" + RAW_PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid phone number or password"));

        mockMvc.perform(delete("/api/auth/account")
                        .header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + RAW_PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized());

        assertTrue(userRepository.findById(user.getId()).isPresent());
        assertEquals(1, deviceRepository.findByOwnerIdOrderByIdDesc(user.getId()).size());
    }

    @Test
    void expiredJwtIsRejectedAndDoesNotDeleteAccount() throws Exception {
        User user = registerUser();
        JwtService expiredJwtService = new JwtService(jwtSecret, -1000L);
        String expiredToken = expiredJwtService.generateToken(user.getId(), user.getPhone(), 0L);

        mockMvc.perform(delete("/api/auth/account")
                        .header("Origin", ORIGIN)
                        .header("Authorization", "Bearer " + expiredToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + RAW_PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized());

        assertTrue(userRepository.findById(user.getId()).isPresent());
    }

    @Test
    void repeatedLoginAttemptsAreRateLimited() throws Exception {
        User user = registerUser();
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .header("Origin", ORIGIN)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"phone\":\"" + user.getEmail() + "\",\"password\":\"WrongPass999\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/auth/login")
                        .header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + user.getEmail() + "\",\"password\":\"" + RAW_PASSWORD + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("Too many attempts. Please try again later."));
        assertTrue(userRepository.findById(user.getId()).isPresent());
    }
}
