package com.freeutils.homeautomation.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the real Spring Security + CORS filter chain for the public Hostinger webpage.
 * Only the exact HTTPS origin may call the two reused auth endpoints, and CORS never
 * bypasses JWT authentication.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:cors_web_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "app.tcp.enabled=false",
        "app.scheduler.enabled=false",
        "app.gmail.api.enabled=false",
        "app.jwt.secret=cors-test-only-jwt-secret-key-with-more-than-32-bytes"
})
@AutoConfigureMockMvc
class PublicDeleteAccountCorsTest {

    private static final String ALLOWED_ORIGIN = "https://privacypolicies.freeutils.store";

    @Autowired private MockMvc mockMvc;

    @Test
    void loginPreflightAllowsExactOriginOnly() throws Exception {
        mockMvc.perform(options("/api/auth/login")
                        .header("Origin", ALLOWED_ORIGIN)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ALLOWED_ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Credentials", (String) null));
    }

    @Test
    void deleteAccountPreflightAllowsExactOriginAndAuthHeaders() throws Exception {
        mockMvc.perform(options("/api/auth/account")
                        .header("Origin", ALLOWED_ORIGIN)
                        .header("Access-Control-Request-Method", "DELETE")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ALLOWED_ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Methods",
                        org.hamcrest.Matchers.containsString("DELETE")))
                .andExpect(header().string("Access-Control-Allow-Headers",
                        org.hamcrest.Matchers.containsString("authorization")))
                .andExpect(header().string("Access-Control-Allow-Credentials", (String) null));
    }

    @Test
    void otherOriginsAreRejectedIncludingLookalikeAndWildcardNeverReturned() throws Exception {
        for (String origin : new String[]{
                "https://evil.example",
                "https://privacypolicies.freeutils.store.evil.example",
                "http://privacypolicies.freeutils.store"}) {
            mockMvc.perform(options("/api/auth/login")
                            .header("Origin", origin)
                            .header("Access-Control-Request-Method", "POST"))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string("Access-Control-Allow-Origin", (String) null));
        }
    }

    @Test
    void corsIsNotEnabledForUnrelatedEndpoints() throws Exception {
        mockMvc.perform(get("/api/devices/list")
                        .header("Origin", ALLOWED_ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Origin", (String) null));
    }

    @Test
    void allowedOriginDoesNotBypassDeleteAuthentication() throws Exception {
        mockMvc.perform(delete("/api/auth/account")
                        .header("Origin", ALLOWED_ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"anything\"}"))
                .andExpect(status().isUnauthorized());
    }
}
