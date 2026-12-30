package com.freeutils.homeautomation.security;

import com.freeutils.homeautomation.controller.AuthController;
import com.freeutils.homeautomation.dto.AuthResponse;
import com.freeutils.homeautomation.dto.LoginRequest;
import com.freeutils.homeautomation.entity.User;
import com.freeutils.homeautomation.exception.GlobalExceptionHandler;
import com.freeutils.homeautomation.repository.UserRepository;
import com.freeutils.homeautomation.service.AuthService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the 7-day user JWT lifetime and server-side logout invalidation.
 * Uses a fixed test-only signing key; never logs token values.
 */
class JwtSessionLifetimeTest {

    private static final String TEST_SECRET =
            "unit-test-only-jwt-secret-key-with-more-than-32-bytes-0123456789";
    private static final long SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000; // 604800000

    private UserRepository userRepository;
    private BCryptPasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthService authService;
    private JwtAuthenticationFilter filter;
    private User user;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = new BCryptPasswordEncoder();
        jwtService = new JwtService(TEST_SECRET, SEVEN_DAYS_MS);
        authService = new AuthService(userRepository, passwordEncoder, jwtService);
        filter = new JwtAuthenticationFilter(jwtService, userRepository);

        user = new User();
        user.setId(7L);
        user.setName("Test User");
        user.setPhone("9999999999");
        user.setEmail("user@example.com");
        user.setPassword(passwordEncoder.encode("correct-password"));
        user.setDevices("");
        user.setTokenVersion(0L);
        SecurityContextHolder.clearContext();
    }

    private LoginRequest loginRequest(String password) {
        LoginRequest request = new LoginRequest();
        request.setPhone("9999999999");
        request.setPassword(password);
        return request;
    }

    private Claims claims(String token) {
        return Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8)))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    @Test
    void loginIssuesTokenWithSevenDayLifetimeAndTokenVersion() {
        when(userRepository.findByPhone("9999999999")).thenReturn(Optional.of(user));

        AuthResponse response = authService.login(loginRequest("correct-password"));
        assertNotNull(response.getToken());

        Claims c = claims(response.getToken());
        assertEquals("7", c.getSubject());
        assertEquals(SEVEN_DAYS_MS, c.getExpiration().getTime() - c.getIssuedAt().getTime());
        assertEquals(0L, ((Number) c.get("ver")).longValue());
        assertTrue(jwtService.isTokenValid(response.getToken()));
    }

    @Test
    void tokenRemainsValidAcrossSevenDaysMinusOneSecond() {
        when(userRepository.findByPhone("9999999999")).thenReturn(Optional.of(user));
        String token = authService.login(loginRequest("correct-password")).getToken();
        Claims issued = claims(token);

        // Simulate a clock just before the 7-day expiry; parsing must not throw.
        Date beforeExpiry = new Date(issued.getIssuedAt().getTime() + SEVEN_DAYS_MS - 1000);
        Claims parsed = Jwts.parser()
                .clock(() -> beforeExpiry)
                .verifyWith(Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8)))
                .build()
                .parseSignedClaims(token)
                .getPayload();
        assertEquals("7", parsed.getSubject());
        assertEquals(0L, jwtService.extractTokenVersion(token));
    }

    @Test
    void tokenIsRejectedAtSevenDayExpiry() {
        when(userRepository.findByPhone("9999999999")).thenReturn(Optional.of(user));
        String token = authService.login(loginRequest("correct-password")).getToken();
        Claims issued = claims(token);
        Date afterExpiry = new Date(issued.getExpiration().getTime() + 1000);

        org.junit.jupiter.api.Assertions.assertThrows(io.jsonwebtoken.ExpiredJwtException.class,
                () -> Jwts.parser()
                        .clock(() -> afterExpiry)
                        .verifyWith(Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8)))
                        .build()
                        .parseSignedClaims(token));
    }

    @Test
    void expiredTokenIsRejectedByJwtServiceAndFilter() throws Exception {
        JwtService shortLived = new JwtService(TEST_SECRET, 10L);
        String expired = shortLived.generateToken(7L, "9999999999", 0L);
        Thread.sleep(30);

        assertFalse(shortLived.isTokenValid(expired));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + expired);
        filter.doFilter(request, new MockHttpServletResponse(), mock(FilterChain.class));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void logoutRevokesExistingTokenAndNewLoginSucceeds() throws Exception {
        when(userRepository.findByPhone("9999999999")).thenReturn(Optional.of(user));
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenReturn(user);

        String oldToken = authService.login(loginRequest("correct-password")).getToken();
        authenticate(oldToken);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());

        authService.logout(7L);
        verify(userRepository).save(user);
        assertEquals(1L, user.getTokenVersion());

        SecurityContextHolder.clearContext();
        authenticate(oldToken);
        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "Token issued before logout must be rejected");

        String newToken = authService.login(loginRequest("correct-password")).getToken();
        assertEquals(1L, claims(newToken).get("ver", Number.class).longValue());
        authenticate(newToken);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void tokenForDeletedUserIsRejected() throws Exception {
        when(userRepository.findById(7L)).thenReturn(Optional.empty());
        String token = jwtService.generateToken(7L, "9999999999", 0L);
        authenticate(token);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void logoutWithoutAuthenticatedPrincipalReturnsUnauthorized() throws Exception {
        AuthService mockAuthService = mock(AuthService.class);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(mockAuthService,
                        mock(com.freeutils.homeautomation.service.AccountDeletionService.class),
                        new com.freeutils.homeautomation.service.AuthRateLimiter()))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidCredentialsStillRejected() {
        when(userRepository.findByPhone("9999999999")).thenReturn(Optional.of(user));
        org.junit.jupiter.api.Assertions.assertThrows(BadCredentialsException.class,
                () -> authService.login(loginRequest("wrong-password")));
    }

    private void authenticate(String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        filter.doFilter(request, new MockHttpServletResponse(), mock(FilterChain.class));
    }
}
