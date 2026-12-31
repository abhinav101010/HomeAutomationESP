package com.freeutils.homeautomation.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.model.Scheduler;
import com.freeutils.homeautomation.model.SchedulerExecutionHistory;
import com.freeutils.homeautomation.model.User;
import com.freeutils.homeautomation.network.dto.AuthResponse;
import com.freeutils.homeautomation.network.dto.ChangePasswordRequest;
import com.freeutils.homeautomation.network.dto.DeleteAccountRequest;
import com.freeutils.homeautomation.network.dto.DeviceRequest;
import com.freeutils.homeautomation.network.dto.ForgotPasswordRequest;
import com.freeutils.homeautomation.network.dto.LoginRequest;
import com.freeutils.homeautomation.network.dto.RegisterRequest;
import com.freeutils.homeautomation.network.dto.ResetPasswordRequest;
import com.freeutils.homeautomation.network.dto.SchedulerRequest;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.junit.Test;

import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;

public class GsonModelContractTest {

    private final Gson gson = new Gson();

    @Test
    public void loginRequest_serializesBackendFieldNames() {
        String json = gson.toJson(new LoginRequest("9876543210", "secret"));
        assertTrue(json.contains("\"phone\":\"9876543210\""));
        assertTrue(json.contains("\"password\":\"secret\""));
    }

    @Test
    public void registerAndPasswordRequests_serializeExpectedFields() {
        assertTrue(gson.toJson(new RegisterRequest("A", "1", "a@b.com", "p")).contains("\"email\":\"a@b.com\""));
        assertTrue(gson.toJson(new ForgotPasswordRequest("a@b.com")).contains("\"email\":\"a@b.com\""));
        assertTrue(gson.toJson(new ResetPasswordRequest("t", "n", "c")).contains("\"confirmPassword\":\"c\""));
        assertTrue(gson.toJson(new ChangePasswordRequest("o", "n", "c")).contains("\"currentPassword\":\"o\""));
        assertTrue(gson.toJson(new DeleteAccountRequest("p")).contains("\"password\":\"p\""));
    }

    @Test
    public void authResponse_deserializes() {
        AuthResponse response = gson.fromJson(
                "{\"token\":\"jwt\",\"userId\":7,\"name\":\"N\",\"phone\":\"1\",\"email\":\"e@x.com\"}",
                AuthResponse.class);
        assertEquals("jwt", response.getToken());
        assertEquals(Long.valueOf(7), response.getUserId());
        assertEquals("N", response.getName());
        assertEquals("1", response.getPhone());
        assertEquals("e@x.com", response.getEmail());
    }

    @Test
    public void apiResponse_authResponse_deserializesWithTypeToken() {
        Type type = new TypeToken<ApiResponse<AuthResponse>>() {}.getType();
        ApiResponse<AuthResponse> response = gson.fromJson(
                "{\"success\":true,\"message\":\"ok\",\"data\":{\"token\":\"jwt\",\"userId\":1,\"name\":\"N\",\"phone\":\"P\",\"email\":\"E\"}}",
                type);
        assertTrue(response.isSuccess());
        assertEquals("ok", response.getMessage());
        assertNotNull(response.getData());
        assertEquals("jwt", response.getData().getToken());
    }

    @Test
    public void apiResponse_deviceList_deserializesWithTypeToken() {
        Type type = new TypeToken<ApiResponse<List<Device>>>() {}.getType();
        ApiResponse<List<Device>> response = gson.fromJson(
                "{\"success\":true,\"message\":\"ok\",\"data\":[{\"id\":1,\"name\":\"Lamp\",\"uniqueId\":\"U1\",\"ssid\":\"S\",\"status\":\"1010\",\"online\":true}]}",
                type);
        assertTrue(response.isSuccess());
        assertNotNull(response.getData());
        assertEquals(1, response.getData().size());
        Device d = response.getData().get(0);
        assertEquals(1L, d.getId());
        assertEquals("Lamp", d.getName());
        assertEquals("U1", d.getUniqueId());
        assertEquals("1010", d.getStatus());
        assertTrue(d.isOnline());
    }

    @Test
    public void apiResponse_scheduler_deserializes() {
        Type type = new TypeToken<ApiResponse<Scheduler>>() {}.getType();
        ApiResponse<Scheduler> response = gson.fromJson(
                "{\"success\":true,\"message\":\"ok\",\"data\":{\"id\":5,\"name\":\"Morning\",\"time\":\"06:30\",\"date\":\"2026-12-31\",\"timezone\":\"Asia/Kolkata\",\"repeatType\":\"DAILY\",\"repeatDays\":[1],\"relayStates\":\"1000\",\"enabled\":true,\"completed\":false,\"devices\":[{\"id\":2,\"name\":\"Fan\",\"uniqueId\":\"D2\",\"online\":false}]}}",
                type);
        assertNotNull(response.getData());
        Scheduler s = response.getData();
        assertEquals(5L, s.getId());
        assertEquals("Morning", s.getName());
        assertEquals("DAILY", s.getRepeatType());
        assertEquals("1000", s.getRelayStates());
        assertTrue(s.isEnabled());
        assertFalse(s.isCompleted());
        assertNotNull(s.getDevices());
        assertEquals(1, s.getDevices().size());
        assertEquals("D2", s.getDevices().get(0).getUniqueId());
    }

    @Test
    public void apiResponse_schedulerHistory_deserializes() {
        Type type = new TypeToken<ApiResponse<List<SchedulerExecutionHistory>>>() {}.getType();
        ApiResponse<List<SchedulerExecutionHistory>> response = gson.fromJson(
                "{\"success\":true,\"message\":\"ok\",\"data\":[{\"id\":9,\"occurrenceAt\":\"2026-12-31T06:30:00Z\",\"executedAt\":\"2026-12-31T06:30:01Z\",\"status\":\"SUCCESS\",\"failureReason\":null,\"deviceResults\":[{\"deviceId\":2,\"deviceName\":\"Fan\",\"status\":\"SUCCESS\",\"message\":\"ok\"}]}]}",
                type);
        assertNotNull(response.getData());
        assertEquals(1, response.getData().size());
        SchedulerExecutionHistory h = response.getData().get(0);
        assertEquals(9L, (long) h.getId());
        assertEquals("SUCCESS", h.getStatus());
        assertNotNull(h.getDeviceResults());
        assertEquals("Fan", h.getDeviceResults().get(0).getDeviceName());
    }

    @Test
    public void schedulerRequest_serializesExpectedFields() {
        SchedulerRequest req = new SchedulerRequest();
        req.setName("N");
        req.setTime("06:30");
        req.setDate("2026-12-31");
        req.setTimezone("Asia/Kolkata");
        req.setRepeatType("DAILY");
        req.setRepeatDays(java.util.Collections.singletonList(Integer.valueOf(1)));
        req.setRelayStates("1000");
        req.setDeviceIds(Arrays.asList(Long.valueOf(1L), Long.valueOf(2L)));
        req.setEnabled(true);
        String json = gson.toJson(req);
        assertTrue(json.contains("\"name\":\"N\""));
        assertTrue(json.contains("\"repeatType\":\"DAILY\""));
        assertTrue(json.contains("\"relayStates\":\"1000\""));
        assertTrue(json.contains("\"deviceIds\""));
    }

    @Test
    public void deviceRequest_serializesPasswordFieldName() {
        String json = gson.toJson(new DeviceRequest("Lamp", "U1", "SSID", "pw"));
        assertTrue(json.contains("\"uniqueId\":\"U1\""));
        assertTrue(json.contains("\"password\":\"pw\""));
    }

    @Test
    public void user_roundTrip() {
        User user = new User(1, "N", "P", "E");
        String json = gson.toJson(user);
        User back = gson.fromJson(json, User.class);
        assertEquals(1, back.getId());
        assertEquals("N", back.getName());
        assertEquals("P", back.getPhone());
        assertEquals("E", back.getEmail());
    }
}
