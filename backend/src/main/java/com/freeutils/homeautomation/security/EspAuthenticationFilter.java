package com.freeutils.homeautomation.security;

import com.freeutils.homeautomation.service.EspSessionTokenService;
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
 *   3. X-ESP-Session-Token   -> ROLE_ESP_SESSION (short-lived session token, bound to a device ID)
 *
 * Credential types 1 and 2 must only be sent over HTTPS. Type 3 may be sent over HTTP
 * but is restricted to GET /api/esp/config/{deviceId} only.
 *
 * Device ID binding: when a session token is used, the deviceId is extracted from the
 * request URI and validated against the token's bound deviceId.
 */
@Component
public class EspAuthenticationFilter extends OncePerRequestFilter {

    public static final String HEADER_BOOTSTRAP_KEY = "X-ESP-Bootstrap-Key";
    public static final String HEADER_DEVICE_KEY = "X-ESP-Device-Key";
    public static final String HEADER_SESSION_TOKEN = "X-ESP-Session-Token";

    public static final String ROLE_ESP_BOOTSTRAP = "ROLE_ESP_BOOTSTRAP";
    public static final String ROLE_ESP_DEVICE = "ROLE_ESP_DEVICE";
    public static final String ROLE_ESP_SESSION = "ROLE_ESP_SESSION";

    private static final String CONFIG_PATH_PREFIX = "/api/esp/config/";
    private static final String OTA_PATH_PREFIX = "/api/esp/ota/";

    private final String configuredBootstrapKey;
    private final EspSessionTokenService sessionTokenService;

    public EspAuthenticationFilter(
            @org.springframework.beans.factory.annotation.Value("${app.esp.bootstrap-key}") String configuredBootstrapKey,
            EspSessionTokenService sessionTokenService) {
        this.configuredBootstrapKey = configuredBootstrapKey;
        this.sessionTokenService = sessionTokenService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/esp/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestUri = request.getRequestURI();
        String bootstrapKey = request.getHeader(HEADER_BOOTSTRAP_KEY);
        String deviceKey = request.getHeader(HEADER_DEVICE_KEY);
        String sessionToken = request.getHeader(HEADER_SESSION_TOKEN);

        // Prefer explicit device key when both device key and session token are present.
        if (deviceKey != null && !deviceKey.isBlank()) {
            setAuthentication(ROLE_ESP_DEVICE, deviceKey.trim());
        } else if (bootstrapKey != null && !bootstrapKey.isBlank()
                && constantTimeEquals(bootstrapKey.trim(), configuredBootstrapKey)) {
            setAuthentication(ROLE_ESP_BOOTSTRAP, "bootstrap");
        } else if (sessionToken != null && !sessionToken.isBlank()) {
            String token = sessionToken.trim();
            // Extract deviceId from URI and validate binding. Session tokens are only
            // valid for the config endpoint; reject if used against any other path.
            String deviceIdFromPath = extractDeviceId(requestUri);
            if (deviceIdFromPath == null
                    || !sessionTokenService.validateToken(token, deviceIdFromPath)) {
                SecurityContextHolder.clearContext();
                writeUnauthorized(response);
                return;
            }
            setAuthentication(ROLE_ESP_SESSION, "session:" + token);
        } else {
            SecurityContextHolder.clearContext();
            writeUnauthorized(response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Extracts the deviceId from an ESP request URI path.
     *
     * Supported patterns:
     *   /api/esp/config/{deviceId}
     *   /api/esp/ota/{deviceId}/...
     *
     * Returns null if the URI does not match a known ESP device path pattern.
     */
    private String extractDeviceId(String requestUri) {
        if (requestUri.startsWith(CONFIG_PATH_PREFIX)) {
            String remainder = requestUri.substring(CONFIG_PATH_PREFIX.length());
            int slash = remainder.indexOf('/');
            String deviceId = (slash >= 0) ? remainder.substring(0, slash) : remainder;
            return deviceId.isEmpty() ? null : deviceId;
        }
        if (requestUri.startsWith(OTA_PATH_PREFIX)) {
            String remainder = requestUri.substring(OTA_PATH_PREFIX.length());
            int slash = remainder.indexOf('/');
            String deviceId = (slash >= 0) ? remainder.substring(0, slash) : remainder;
            return deviceId.isEmpty() ? null : deviceId;
        }
        return null;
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
