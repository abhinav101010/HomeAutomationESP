package com.freeutils.homeautomation.tcp;

import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class DeviceConnectionManager {
    private static final Logger log = LoggerFactory.getLogger(DeviceConnectionManager.class);
    public static final AttributeKey<String> DEVICE_ID_ATTR = AttributeKey.valueOf("deviceId");
    public static final AttributeKey<Boolean> AUTHENTICATED_ATTR = AttributeKey.valueOf("authenticated");

    private final ConcurrentMap<String, DeviceSession> sessionsByDeviceId = new ConcurrentHashMap<>();

    public boolean registerAuthenticated(String deviceId, Channel channel) {
        DeviceSession newSession = new DeviceSession(deviceId, channel);
        channel.attr(DEVICE_ID_ATTR).set(deviceId);
        channel.attr(AUTHENTICATED_ATTR).set(Boolean.TRUE);

        final DeviceSession[] replaced = new DeviceSession[1];
        sessionsByDeviceId.compute(deviceId, (id, existing) -> {
            replaced[0] = existing;
            return newSession;
        });
        if (replaced[0] != null && replaced[0].getChannel() != channel) {
            Channel old = replaced[0].getChannel();
            log.info("Replacing existing TCP session for deviceId={} oldChannel={} newChannel={}", deviceId, old.id(), channel.id());
            old.attr(AUTHENTICATED_ATTR).set(Boolean.FALSE);
            old.close();
        }
        log.info("TCP device authenticated deviceId={} channel={} onlineCount={}", deviceId, channel.id(), sessionsByDeviceId.size());
        return true;
    }


    public void removeChannel(Channel channel) {
        String deviceId = channel.attr(DEVICE_ID_ATTR).get();
        if (deviceId == null) return;
        sessionsByDeviceId.computeIfPresent(deviceId, (id, existing) -> {
            if (existing.getChannel() == channel) {
                log.info("TCP session removed deviceId={} channel={} onlineCount={}", deviceId, channel.id(), Math.max(0, sessionsByDeviceId.size() - 1));
                return null;
            }
            return existing;
        });
    }

    public DeviceSession getSession(String deviceId) {
        return sessionsByDeviceId.get(deviceId);
    }

    public boolean isDeviceOnline(String deviceId) {
        DeviceSession s = sessionsByDeviceId.get(deviceId);
        return s != null && s.getChannel().isActive() && Boolean.TRUE.equals(s.getChannel().attr(AUTHENTICATED_ATTR).get());
    }

    public boolean isCurrentSession(String deviceId, Channel channel) {
        DeviceSession s = sessionsByDeviceId.get(deviceId);
        return s != null && s.getChannel() == channel && channel.isActive()
                && Boolean.TRUE.equals(channel.attr(AUTHENTICATED_ATTR).get());
    }

    public boolean sendToDevice(String deviceId, Object message) {
        DeviceSession s = sessionsByDeviceId.get(deviceId);
        if (s == null) return false;
        Channel ch = s.getChannel();
        if (!ch.isActive() || !Boolean.TRUE.equals(ch.attr(AUTHENTICATED_ATTR).get())) return false;
        if (!ch.isWritable()) {
            log.warn("TCP channel not writable, closing deviceId={} channel={}", deviceId, ch.id());
            ch.close();
            return false;
        }
        ch.writeAndFlush(message).addListener(f -> {
            if (!f.isSuccess()) {
                log.warn("TCP write failed deviceId={} channel={} errType={}", deviceId, ch.id(),
                        f.cause() == null ? "unknown" : f.cause().getClass().getSimpleName());
                ch.close();
            }
        });
        return true;
    }

    public void disconnectDevice(String deviceId) {
        DeviceSession s = sessionsByDeviceId.get(deviceId);
        if (s != null) {
            s.getChannel().close();
        }
    }

    /**
     * Closes and evicts the active session for a device. Used during account
     * deletion after DB commit so deleted devices cannot remain authenticated.
     */
    public void disconnectAndEvict(String deviceId) {
        if (deviceId == null) return;
        DeviceSession s = sessionsByDeviceId.remove(deviceId);
        if (s != null) {
            Channel ch = s.getChannel();
            ch.attr(AUTHENTICATED_ATTR).set(Boolean.FALSE);
            try {
                ch.close();
            } catch (Exception ignored) {
                // best-effort cleanup
            }
            log.info("TCP session evicted deviceId={} channel={}", deviceId, ch.id());
        }
    }

    public int getConnectedDeviceCount() {
        return (int) sessionsByDeviceId.values().stream()
                .filter(s -> s.getChannel().isActive() && Boolean.TRUE.equals(s.getChannel().attr(AUTHENTICATED_ATTR).get()))
                .count();
    }
}
