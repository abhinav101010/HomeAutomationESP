package com.freeutils.homeautomation.controller;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.EspConfigResponse;
import com.freeutils.homeautomation.exception.GlobalExceptionHandler;
import com.freeutils.homeautomation.exception.ResourceNotFoundException;
import com.freeutils.homeautomation.exception.UnauthorizedEspException;
import com.freeutils.homeautomation.service.EspDeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Controller-level bootstrap regression tests (standalone MockMvc).
 * Verifies HTTP status mapping and JSON contract without touching TCP code.
 */
class EspBootstrapControllerTest {

    private EspDeviceService espDeviceService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        espDeviceService = mock(EspDeviceService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new EspController(espDeviceService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void successfulBootstrapReturns200WithConfigPayload() throws Exception {
        EspConfigResponse payload = new EspConfigResponse(
                "ESP8266-BOOT1", "wifi", "wifi-pass", "0000", "new-device-key", "new-http-key");
        when(espDeviceService.getConfig("ESP8266-BOOT1"))
                .thenReturn(ResponseEntity.ok(ApiResponse.ok("Configuration fetched successfully", payload)));

        mockMvc.perform(get("/api/esp/config/ESP8266-BOOT1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Configuration fetched successfully"))
                .andExpect(jsonPath("$.data.deviceId").value("ESP8266-BOOT1"))
                .andExpect(jsonPath("$.data.ssid").value("wifi"))
                .andExpect(jsonPath("$.data.password").value("wifi-pass"))
                .andExpect(jsonPath("$.data.d_status").value("0000"))
                .andExpect(jsonPath("$.data.deviceKey").value("new-device-key"))
                .andExpect(jsonPath("$.data.httpDeviceKey").value("new-http-key"));
    }

    @Test
    void unknownDeviceReturns404() throws Exception {
        when(espDeviceService.getConfig("ESP8266-NOPE"))
                .thenThrow(new ResourceNotFoundException("Device not registered"));

        mockMvc.perform(get("/api/esp/config/ESP8266-NOPE"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Device not registered"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void invalidCredentialsReturn401WithoutLeakingSecrets() throws Exception {
        when(espDeviceService.getConfig("ESP8266-BOOT1"))
                .thenThrow(new UnauthorizedEspException("bad key"));

        mockMvc.perform(get("/api/esp/config/ESP8266-BOOT1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Unauthorized ESP device"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void databaseFailureReturns500GenericMessage() throws Exception {
        when(espDeviceService.getConfig("ESP8266-BOOT1"))
                .thenThrow(new DataAccessResourceFailureException("SQL error referencing d_http_device_key_hash"));

        mockMvc.perform(get("/api/esp/config/ESP8266-BOOT1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }
}
