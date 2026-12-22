package com.freeutils.homeautomation.service;

import com.freeutils.homeautomation.dto.DeviceDetailResponse;
import com.freeutils.homeautomation.dto.DeviceResponse;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.UserRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeviceOnlineStatusTest {

    private DeviceRepository deviceRepository;
    private DeviceConnectionManager connectionManager;
    private DeviceService service;
    private Device device;

    @BeforeEach
    void setUp() {
        deviceRepository = mock(DeviceRepository.class);
        connectionManager = mock(DeviceConnectionManager.class);
        service = new DeviceService(deviceRepository, mock(UserRepository.class), connectionManager);

        device = new Device();
        device.setId(1L);
        device.setOwnerId(10L);
        device.setUniqueId("ESP8266-AAA");
        device.setName("Living Room");
        device.setSsid("wifi");
        device.setWifiPassword("secret");
        device.setStatus("1000");
    }

    @Test
    void listResponseReportsLiveConnectionState() {
        when(deviceRepository.findByOwnerIdOrderByIdDesc(10L)).thenReturn(List.of(device));
        when(connectionManager.isDeviceOnline("ESP8266-AAA")).thenReturn(true);

        List<DeviceResponse> devices = service.getDevices(10L);

        assertEquals(1, devices.size());
        assertTrue(devices.get(0).isOnline());
        verify(connectionManager).isDeviceOnline("ESP8266-AAA");
    }

    @Test
    void detailResponseReportsOfflineWhenNoAuthenticatedSession() {
        when(deviceRepository.findByIdAndOwnerId(1L, 10L)).thenReturn(Optional.of(device));
        when(connectionManager.isDeviceOnline("ESP8266-AAA")).thenReturn(false);

        DeviceDetailResponse detail = service.getDevice(10L, 1L);

        assertFalse(detail.isOnline());
        verify(connectionManager).isDeviceOnline("ESP8266-AAA");
    }
}
