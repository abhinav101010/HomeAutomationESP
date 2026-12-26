package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.SchedulerResponse;
import com.freeutils.homeautomation.exception.GlobalExceptionHandler;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.security.UserPrincipal;
import com.freeutils.homeautomation.service.SchedulerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SchedulerControllerTest {

    private MockMvc mockMvc;
    private SchedulerService schedulerService;

    @BeforeEach
    void setUp() {
        schedulerService = org.mockito.Mockito.mock(SchedulerService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new SchedulerController(schedulerService))
                .setCustomArgumentResolvers(new org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        SecurityContextHolder.clearContext();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new UserPrincipal(10L, "1234567890", "Tester"), null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private SchedulerResponse sampleResponse() {
        SchedulerResponse r = new SchedulerResponse();
        r.setId(5L);
        r.setName("Morning lights");
        r.setTime(LocalTime.of(7, 30));
        r.setTimezone("Asia/Kolkata");
        r.setRelayStates("1010");
        r.setEnabled(true);
        return r;
    }

    @Test
    void listReturnsSchedulersForAuthenticatedUser() throws Exception {
        when(schedulerService.list(10L)).thenReturn(List.of(sampleResponse()));

        mockMvc.perform(get("/api/schedulers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].id").value(5))
                .andExpect(jsonPath("$.data[0].name").value("Morning lights"));

        verify(schedulerService).list(10L);
    }

    @Test
    void createReturns201AndUsesPrincipalIdentity() throws Exception {
        when(schedulerService.createWithDevices(eq(10L), any(), eq(List.of(1L, 2L))))
                .thenReturn(sampleResponse());

        String body = "{\"name\":\"Morning lights\",\"time\":\"07:30:00\",\"timezone\":\"Asia/Kolkata\","
                + "\"repeatType\":\"DAILY\",\"relayStates\":\"1010\",\"deviceIds\":[1,2]}";

        mockMvc.perform(post("/api/schedulers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(5));

        verify(schedulerService).createWithDevices(eq(10L), any(), eq(List.of(1L, 2L)));
    }

    @Test
    void updateReturns200() throws Exception {
        when(schedulerService.update(eq(10L), eq(5L), any(), eq(List.of(1L))))
                .thenReturn(sampleResponse());

        String body = "{\"name\":\"Morning lights\",\"time\":\"07:30:00\",\"timezone\":\"Asia/Kolkata\","
                + "\"repeatType\":\"DAILY\",\"relayStates\":\"1010\",\"deviceIds\":[1]}";

        mockMvc.perform(put("/api/schedulers/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(5));

        verify(schedulerService).update(eq(10L), eq(5L), any(), eq(List.of(1L)));
    }

    @Test
    void deleteReturns200() throws Exception {
        mockMvc.perform(delete("/api/schedulers/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(schedulerService).delete(10L, 5L);
    }

    @Test
    void statusPatchUpdatesEnabledState() throws Exception {
        when(schedulerService.setEnabled(eq(10L), eq(5L), any())).thenReturn(sampleResponse());

        mockMvc.perform(patch("/api/schedulers/5/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(5));

        verify(schedulerService).setEnabled(eq(10L), eq(5L), any());
    }

    @Test
    void reactivateReturns200() throws Exception {
        when(schedulerService.reactivate(eq(10L), eq(5L), any())).thenReturn(sampleResponse());

        mockMvc.perform(patch("/api/schedulers/5/reactivate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-12-31\",\"time\":\"08:00:00\",\"timezone\":\"Asia/Kolkata\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(5));
    }

    @Test
    void historyReturnsList() throws Exception {
        when(schedulerService.history(eq(10L), eq(5L))).thenReturn(List.of());

        mockMvc.perform(get("/api/schedulers/5/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        verify(schedulerService).history(10L, 5L);
    }

    @Test
    void getOtherUsersSchedulerReturns404() throws Exception {
        when(schedulerService.get(eq(10L), eq(99L)))
                .thenThrow(new ResourceNotFoundException("Scheduler not found"));

        mockMvc.perform(get("/api/schedulers/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }
}