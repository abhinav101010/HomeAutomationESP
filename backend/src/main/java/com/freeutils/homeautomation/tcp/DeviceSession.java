package com.freeutils.homeautomation.tcp;

import io.netty.channel.Channel;

import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

public final class DeviceSession {
    private final String deviceId;
    private final Channel channel;
    private final Instant connectedAt;
    private final AtomicLong lastSeenEpochMs = new AtomicLong(System.currentTimeMillis());

    public DeviceSession(String deviceId, Channel channel) {
        this.deviceId = Objects.requireNonNull(deviceId, "deviceId");
        this.channel = Objects.requireNonNull(channel, "channel");
        this.connectedAt = Instant.now();
    }

    public String getDeviceId() { return deviceId; }
    public Channel getChannel() { return channel; }
    public Instant getConnectedAt() { return connectedAt; }

    public void touch() { lastSeenEpochMs.set(System.currentTimeMillis()); }
    public long getLastSeenEpochMs() { return lastSeenEpochMs.get(); }
}
