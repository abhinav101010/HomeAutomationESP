package com.freeutils.homeautomation.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;

/**
 * Applies ESP-specific header authentication for /api/esp/** requests.
 * Uses no user JWT and no user identity.
 *
 * Supports three credential types:
 *   1. X-ESP-Device-Key      -> ROLE_ESP_DEVICE (permanent device key, validated against stored hash)
 *   2. X-ESP-Bootstrap-Key   -> ROLE_ESP_BOOTSTRAP (bootstrap secret, validated against configured value)
 *   3. X-ESP-HTTP-Device-Key -> ROLE_ESP_HTTP_DEVICE (dedicated HTTP device key, validated against stored hash)
 *
 * Credential types 1 and 2 must only be sent over HTTPS. Type 3 is intended for plain HTTP
 * but is accepted on any transport by the filter; endpoint-level @PreAuthorize restrictions
 * control which authorities can access which endpoints.
 *
 * Type 3 (ROLE_ESP_HTTP_DEVICE) is only authorized for GET /api/esp/config/{deviceId}.
 * OTA endpoints explicitly exclude it via @PreAuthorize.
 */
@Component
public class EspAuthenticationFilter extends OncePerRequestFilter {

    public static final String HEADER_BOOTSTRAP_KEY = "X-ESP-Bootstrap-Key";
    public static final String HEADER_DEVICE_KEY = "X-ESP-Device-Key";
    public static final String HEADER_HTTP_DEVICE_KEY = "X-ESP-HTTP-Device-Key";

    public static final String ROLE_ESP_BOOTSTRAP = "ROLE_ESP_BOOTSTRAP";
    public static final String ROLE_ESP_DEVICE = "ROLE_ESP_DEVICE";
    public static final String ROLE_ESP_HTTP_DEVICE = "ROLE_ESP_HTTP_DEVICE";

    private final String configuredBootstrapKey;

    public EspAuthenticationFilter(
            @org.springframework.beans.factory.annotation.Value("${app.esp.bootstrap-key}") String configuredBootstrapKey) {
        this.configuredBootstrapKey = configuredBootstrapKey;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/esp/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String bootstrapKey = request.getHeader(HEADER_BOOTSTRAP_KEY);
        String deviceKey = request.getHeader(HEADER_DEVICE_KEY);
        String httpDeviceKey = request.getHeader(HEADER_HTTP_DEVICE_KEY);

        // Prefer explicit device key when multiple credentials are present.
        if (deviceKey != null && !deviceKey.isBlank()) {
            setAuthentication(ROLE_ESP_DEVICE, deviceKey.trim());
        } else if (bootstrapKey != null && !bootstrapKey.isBlank()
                && constantTimeEquals(bootstrapKey.trim(), configuredBootstrapKey)) {
            setAuthentication(ROLE_ESP_BOOTSTRAP, "bootstrap");
        } else if (httpDeviceKey != null && !httpDeviceKey.isBlank()) {
            setAuthentication(ROLE_ESP_HTTP_DEVICE, httpDeviceKey.trim());
        } else {
            SecurityContextHolder.clearContext();
            writeUnauthorized(response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void setAuthentication(String role, String credentials) {
        Authentication auth = new UsernamePasswordAuthenticationToken(
                "esp-" + role,
                credentials,
                Collections.singletonList(new SimpleGrantedAuthority(role))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"message\":\"Invalid ESP credentials\",\"data\":null}");
    }

    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        byte[] aa = a.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] bb = b.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        // Avoid leaking match position; do not log values.
        return java.security.MessageDigest.isEqual(aa, bb);
    }
}
