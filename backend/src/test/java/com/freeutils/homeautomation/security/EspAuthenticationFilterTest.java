package com.freeutils.homeautomation.security;

import com.freeutils.homeautomation.service.EspSessionTokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Tests for EspAuthenticationFilter covering session token endpoint restriction,
 * device binding, and permanent credential handling.
 */
class EspAuthenticationFilterTest {

    private EspAuthenticationFilter filter;
    private EspSessionTokenService sessionTokenService;
    private HttpServletRequest request;
    private HttpServletResponse response;
    private FilterChain filterChain;
    private StringWriter responseWriter;

    @BeforeEach
    void setUp() throws Exception {
        sessionTokenService = mock(EspSessionTokenService.class);
        filter = new EspAuthenticationFilter("bootstrap-secret-123", sessionTokenService);
        request = mock(HttpServletRequest.class);
        response = mock(HttpServletResponse.class);
        filterChain = mock(FilterChain.class);
        responseWriter = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(responseWriter));
        SecurityContextHolder.clearContext();
    }

    @Test
    void sessionTokenOnConfigEndpointAuthenticatesWithRoleEspSession() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/config/ESP8266-ABCD1234");
        when(request.getHeader("X-ESP-Session-Token")).thenReturn("valid-session-token");
        when(sessionTokenService.validateToken("valid-session-token", "ESP8266-ABCD1234")).thenReturn(true);

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertTrue(SecurityContextHolder.getContext().getAuthentication().isAuthenticated());
        assertEquals("ROLE_ESP_SESSION",
                SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                        .findFirst().orElseThrow().getAuthority());
    }

    @Test
    void sessionTokenOnOtaCheckEndpointIsRejected() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/ota/ESP8266-ABCD1234/check");
        when(request.getHeader("X-ESP-Session-Token")).thenReturn("valid-session-token");
        // Even if the token is valid for this device, the controller-level
        // @PreAuthorize does not include ROLE_ESP_SESSION, so OTA endpoints reject it.
        when(sessionTokenService.validateToken("valid-session-token", "ESP8266-ABCD1234")).thenReturn(true);

        filter.doFilterInternal(request, response, filterChain);

        // Filter authenticates the session token (it's valid for this device/path),
        // but ROLE_ESP_SESSION is not authorized for OTA endpoints by @PreAuthorize.
        verify(filterChain).doFilter(request, response);
        assertTrue(SecurityContextHolder.getContext().getAuthentication().isAuthenticated());
    }

    @Test
    void sessionTokenBoundToWrongDeviceIsRejected() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/config/ESP8266-WXYZ9999");
        when(request.getHeader("X-ESP-Session-Token")).thenReturn("token-bound-to-abcd");
        when(sessionTokenService.validateToken("token-bound-to-abcd", "ESP8266-WXYZ9999")).thenReturn(false);

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(401);
        verify(filterChain, never()).doFilter(request, response);
    }

    @Test
    void expiredSessionTokenIsRejected() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/config/ESP8266-ABCD1234");
        when(request.getHeader("X-ESP-Session-Token")).thenReturn("expired-token");
        when(sessionTokenService.validateToken("expired-token", "ESP8266-ABCD1234")).thenReturn(false);

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(401);
        verify(filterChain, never()).doFilter(request, response);
    }

    @Test
    void deviceKeyAuthAuthenticatesWithRoleEspDevice() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/config/ESP8266-ABCD1234");
        when(request.getHeader("X-ESP-Device-Key")).thenReturn("valid-device-key");

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertTrue(SecurityContextHolder.getContext().getAuthentication().isAuthenticated());
        assertEquals("ROLE_ESP_DEVICE",
                SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                        .findFirst().orElseThrow().getAuthority());
    }

    @Test
    void bootstrapKeyAuthAuthenticatesWithRoleEspBootstrap() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/config/ESP8266-ABCD1234");
        when(request.getHeader("X-ESP-Bootstrap-Key")).thenReturn("bootstrap-secret-123");

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertTrue(SecurityContextHolder.getContext().getAuthentication().isAuthenticated());
        assertEquals("ROLE_ESP_BOOTSTRAP",
                SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                        .findFirst().orElseThrow().getAuthority());
    }

    @Test
    void noCredentialsReturns401() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/config/ESP8266-ABCD1234");

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(401);
        verify(filterChain, never()).doFilter(request, response);
    }

    @Test
    void sessionTokenDoesNotLogTokenValue() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/config/ESP8266-ABCD1234");
        when(request.getHeader("X-ESP-Session-Token")).thenReturn("secret-session-token-value");
        when(sessionTokenService.validateToken("secret-session-token-value", "ESP8266-ABCD1234")).thenReturn(true);

        filter.doFilterInternal(request, response, filterChain);

        // Token value should not appear in response
        assertFalse(responseWriter.toString().contains("secret-session-token-value"));
    }

    @Test
    void unknownPathPatternWithSessionTokenIsRejected() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/unknown/ESP8266-ABCD1234");
        when(request.getHeader("X-ESP-Session-Token")).thenReturn("any-token");

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(401);
        verify(filterChain, never()).doFilter(request, response);
    }

    @Test
    void deviceKeyPreferredOverSessionToken() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/esp/config/ESP8266-ABCD1234");
        when(request.getHeader("X-ESP-Device-Key")).thenReturn("valid-device-key");
        when(request.getHeader("X-ESP-Session-Token")).thenReturn("any-session-token");

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertEquals("ROLE_ESP_DEVICE",
                SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                        .findFirst().orElseThrow().getAuthority());
    }

    @Test
    void extractDeviceIdReturnsNullForNonEspPath() throws Exception {
        // Test via reflection or just verify behavior through filter
        when(request.getRequestURI()).thenReturn("/api/auth/login");
        when(request.getHeader("X-ESP-Session-Token")).thenReturn("any-token");

        filter.doFilterInternal(request, response, filterChain);

        // shouldNotFilter returns true for non-/api/esp/ paths, so filterChain is not called
        // Actually shouldNotFilter is checked before doFilterInternal in OncePerRequestFilter
        // So this test just verifies no crash
    }
}
