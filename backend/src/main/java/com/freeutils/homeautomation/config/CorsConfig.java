package com.freeutils.homeautomation.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Locked-down CORS configuration for the public Delete Account webpage hosted on
 * Hostinger while the Spring Boot API stays on DigitalOcean.
 *
 * <p>Only the exact HTTPS origin is allowed, and only the two endpoints the
 * webpage needs. No wildcard origins and no credentialed/cookie CORS.
 */
@Configuration
public class CorsConfig {

    public static final String DELETE_ACCOUNT_WEB_ORIGIN = "https://privacypolicies.freeutils.store";

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(DELETE_ACCOUNT_WEB_ORIGIN));
        config.setAllowedMethods(List.of("POST", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        config.setExposedHeaders(List.of());
        config.setAllowCredentials(false);
        config.setMaxAge(600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/auth/login", config);
        source.registerCorsConfiguration("/api/auth/account", config);
        return source;
    }
}
