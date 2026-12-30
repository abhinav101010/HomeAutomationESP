package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.exception.BadRequestException;
import com.freeutils.homeautomation.exception.GlobalExceptionHandler;
import com.freeutils.homeautomation.security.UserPrincipal;
import com.freeutils.homeautomation.service.AccountDeletionService;
import com.freeutils.homeautomation.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerAccountDeletionTest {

    private final AuthService authService = mock(AuthService.class);
    private final AccountDeletionService deletionService = mock(AccountDeletionService.class);

    private MockMvc mockMvc() {
        return mockMvc(new com.freeutils.homeautomation.service.AuthRateLimiter());
    }

    private MockMvc mockMvc(com.freeutils.homeautomation.service.AuthRateLimiter limiter) {
        return MockMvcBuilders.standaloneSetup(new AuthController(authService, deletionService, limiter))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver())
                .build();
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor securityContext(UserPrincipal principal) {
        return req -> {
            if (principal != null) {
                org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                        new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                principal, null, java.util.Collections.emptyList()));
            } else {
                org.springframework.security.core.context.SecurityContextHolder.clearContext();
            }
            return req;
        };
    }

    @org.junit.jupiter.api.AfterEach
    void clearContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void unauthenticatedDeleteReturns401() throws Exception {
        mockMvc().perform(delete("/api/auth/account")
                        .with(securityContext(null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"secret\"}"))
                .andExpect(status().isUnauthorized());
        verify(deletionService, never()).deleteAccount(org.mockito.ArgumentMatchers.anyLong(), anyString());
    }

    @Test
    void authenticatedDeleteWithCorrectPasswordReturns200() throws Exception {
        UserPrincipal principal = new UserPrincipal(42L, "9876543210", "Test User");
        mockMvc().perform(delete("/api/auth/account")
                        .with(securityContext(principal))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Your account and associated data have been permanently deleted."));
        verify(deletionService).deleteAccount(42L, "secret");
    }

    @Test
    void wrongPasswordReturns400AndDoesNotDelete() throws Exception {
        UserPrincipal principal = new UserPrincipal(42L, "9876543210", "Test User");
        doThrow(new BadRequestException("Current password is incorrect"))
                .when(deletionService).deleteAccount(42L, "wrongpw");

        mockMvc().perform(delete("/api/auth/account")
                        .with(securityContext(principal))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"wrongpw\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void blankPasswordReturns400ValidationError() throws Exception {
        UserPrincipal principal = new UserPrincipal(42L, "9876543210", "Test User");
        mockMvc().perform(delete("/api/auth/account")
                        .with(securityContext(principal))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"\"}"))
                .andExpect(status().isBadRequest());
        verify(deletionService, never()).deleteAccount(org.mockito.ArgumentMatchers.anyLong(), anyString());
    }

    @Test
    void bodyPasswordIsIgnoredForUserIdentityUsesAuthenticatedPrincipal() throws Exception {
        UserPrincipal principal = new UserPrincipal(42L, "9876543210", "Test User");
        // Attempt to inject another userId in body is ignored; principal.getId() is used.
        mockMvc().perform(delete("/api/auth/account")
                        .with(securityContext(principal))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"secret\",\"userId\":999}"))
                .andExpect(status().isOk());
        verify(deletionService).deleteAccount(42L, "secret");
        verify(deletionService, never()).deleteAccount(org.mockito.ArgumentMatchers.eq(999L), anyString());
    }

    @Test
    void repeatedRequestsWhenSecondFailsAreSafe() throws Exception {
        UserPrincipal principal = new UserPrincipal(42L, "9876543210", "Test User");
        // Second request arrives with old JWT after account already deleted (JWT filter would reject 401;
        // if service called, user not found -> BadCredentialsException).
        doThrow(new BadRequestException("Current password is incorrect"))
                .when(deletionService).deleteAccount(42L, "again");

        mockMvc().perform(delete("/api/auth/account")
                        .with(securityContext(principal))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"again\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void repeatedDeleteAttemptsAreRateLimited() throws Exception {
        UserPrincipal principal = new UserPrincipal(55L, "9876543215", "Test User");
        MockMvc mvc = mockMvc(new com.freeutils.homeautomation.service.AuthRateLimiter());
        for (int i = 0; i < 5; i++) {
            mvc.perform(delete("/api/auth/account")
                            .with(securityContext(principal))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"secret\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(delete("/api/auth/account")
                        .with(securityContext(principal))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"secret\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("Too many attempts. Please try again later."));
        verify(deletionService, org.mockito.Mockito.times(5)).deleteAccount(55L, "secret");
    }
}
