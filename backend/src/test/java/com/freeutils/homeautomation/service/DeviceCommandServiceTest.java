package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.ApiResponse;
import com.freeutils.homeautomation.dto.RelayCommandRequest;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import com.freeutils.homeautomation.tcp.TcpCommandService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeviceCommandServiceTest {

    private DeviceRepository deviceRepository;
    private DeviceConnectionManager connectionManager;
    private TcpCommandService tcpCommandService;
    private DeviceCommandService service;
    private Device device;

    @BeforeEach
    void setUp() {
        deviceRepository = mock(DeviceRepository.class);
        connectionManager = mock(DeviceConnectionManager.class);
        tcpCommandService = mock(TcpCommandService.class);
        service = new DeviceCommandService(deviceRepository, connectionManager, tcpCommandService);

        device = new Device();
        device.setId(1L);
        device.setOwnerId(10L);
        device.setUniqueId("ESP8266-AAA");
        device.setStatus("0000");
        when(deviceRepository.findByIdAndOwnerIdForUpdate(1L, 10L)).thenReturn(Optional.of(device));
        when(deviceRepository.saveAndFlush(any(Device.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void offlineDeviceStillPersistsDesiredStatusAndReturnsQueuedSuccess() {
        when(connectionManager.isDeviceOnline("ESP8266-AAA")).thenReturn(false);

        ResponseEntity<ApiResponse<Map<String, Object>>> resp = service.sendRelayCommand(10L, 1L, req(1, "ON"));

        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertTrue(resp.getBody().isSuccess());
        assertEquals("1000", device.getStatus());
        verify(deviceRepository).saveAndFlush(device);
        verify(tcpCommandService, never()).sendRelayCommand(anyString(), anyInt(), anyString());

        Map<String, Object> data = resp.getBody().getData();
        assertEquals(true, data.get("queued"));
        assertEquals(false, data.get("deviceOnline"));
        assertEquals(false, data.get("sent"));
        assertEquals(false, data.get("acknowledged"));
        assertEquals("1000", data.get("status"));
    }

    @Test
    void onlineDevicePersistsStatusThenPushesTcpCommand() {
        when(connectionManager.isDeviceOnline("ESP8266-AAA")).thenReturn(true);
        when(tcpCommandService.sendRelayCommand("ESP8266-AAA", 2, "ON"))
                .thenReturn(TcpCommandService.CommandDispatchResult.acked("cmd-1"));

        ResponseEntity<ApiResponse<Map<String, Object>>> resp = service.sendRelayCommand(10L, 1L, req(2, "ON"));

        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertTrue(resp.getBody().isSuccess());
        assertEquals("0100", device.getStatus());
        verify(deviceRepository).saveAndFlush(device);
        verify(tcpCommandService).sendRelayCommand("ESP8266-AAA", 2, "ON");

        Map<String, Object> data = resp.getBody().getData();
        assertEquals(false, data.get("queued"));
        assertEquals(true, data.get("deviceOnline"));
        assertEquals(true, data.get("sent"));
        assertEquals(true, data.get("acknowledged"));
        assertEquals("cmd-1", data.get("commandId"));
        assertEquals("0100", data.get("status"));
    }

    @Test
    void onlineDeviceThatDisconnectsBeforeDeliveryReturnsQueuedSuccess() {
        when(connectionManager.isDeviceOnline("ESP8266-AAA")).thenReturn(true);
        when(tcpCommandService.sendRelayCommand("ESP8266-AAA", 1, "ON"))
                .thenReturn(TcpCommandService.CommandDispatchResult.offline());

        ResponseEntity<ApiResponse<Map<String, Object>>> resp = service.sendRelayCommand(10L, 1L, req(1, "ON"));

        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertTrue(resp.getBody().isSuccess());
        assertEquals("1000", device.getStatus()); // DB already updated
        Map<String, Object> data = resp.getBody().getData();
        assertEquals(true, data.get("queued"));
        assertEquals(false, data.get("deviceOnline"));
        assertEquals(false, data.get("sent"));
    }

    private static RelayCommandRequest req(int relay, String state) {
        RelayCommandRequest r = new RelayCommandRequest();
        r.setRelay(relay);
        r.setState(state);
        return r;
    }
}
