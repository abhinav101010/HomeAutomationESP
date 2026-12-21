package com.freeutils.homeautomation.tcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Service
public class TcpCommandService {
    private static final Logger log = LoggerFactory.getLogger(TcpCommandService.class);

    private final DeviceConnectionManager connectionManager;
    private final ObjectMapper objectMapper;
    private final long commandTimeoutMs;

    private static final class PendingCommand {
        final String deviceId;
        final CompletableFuture<Boolean> future;
        PendingCommand(String deviceId, CompletableFuture<Boolean> future) {
            this.deviceId = deviceId;
            this.future = future;
        }
    }

    private final ConcurrentHashMap<String, PendingCommand> pendingAcks = new ConcurrentHashMap<>();

    public TcpCommandService(DeviceConnectionManager connectionManager,
                             ObjectMapper objectMapper,
                             @Value("${app.tcp.command-timeout-ms:5000}") long commandTimeoutMs) {
        this.connectionManager = connectionManager;
        this.objectMapper = objectMapper;
        this.commandTimeoutMs = commandTimeoutMs;
    }

    public CommandDispatchResult sendRelayCommand(String deviceId, int relay, String state) {
        if (!connectionManager.isDeviceOnline(deviceId)) {
            return CommandDispatchResult.offline();
        }
        String commandId = UUID.randomUUID().toString();
        TcpMessage cmd = TcpMessage.relayCommand(commandId, relay, state);
        CompletableFuture<Boolean> ackFuture = new CompletableFuture<>();
        pendingAcks.put(commandId, new PendingCommand(deviceId, ackFuture));
        try {
            String json = objectMapper.writeValueAsString(cmd);
            boolean sent = connectionManager.sendToDevice(deviceId, json);
            if (!sent) {
                pendingAcks.remove(commandId);
                return CommandDispatchResult.offline();
            }
            try {
                Boolean acked = ackFuture.get(commandTimeoutMs, TimeUnit.MILLISECONDS);
                return Boolean.TRUE.equals(acked)
                        ? CommandDispatchResult.acked(commandId)
                        : CommandDispatchResult.unconfirmed(commandId, "Device reported command failure");
            } catch (InterruptedException ie) {
                pendingAcks.remove(commandId);
                Thread.currentThread().interrupt();
                return CommandDispatchResult.unconfirmed(commandId, "Command interrupted while waiting for acknowledgement");
            } catch (Exception e) {
                pendingAcks.remove(commandId);
                log.warn("TCP command ack timeout/unconfirmed deviceId={} commandId={}", deviceId, commandId);
                return CommandDispatchResult.unconfirmed(commandId, "Command sent but acknowledgement timed out");
            }
        } catch (JsonProcessingException e) {
            pendingAcks.remove(commandId);
            return CommandDispatchResult.error("Failed to encode command");
        }
    }

    public void completeAck(String commandId, boolean success) {
        completeAck(commandId, success, null);
    }

    public void completeAck(String commandId, boolean success, String deviceId) {
        if (commandId == null || commandId.isBlank()) return;
        PendingCommand pending = pendingAcks.get(commandId);
        if (pending == null) return;
        if (deviceId != null && !deviceId.equals(pending.deviceId)) {
            return; // do not allow cross-device ACK correlation
        }
        if (pendingAcks.remove(commandId, pending)) {
            pending.future.complete(success);
        }
    }

    public static final class CommandDispatchResult {
        private final boolean deviceOnline;
        private final boolean sent;
        private final boolean acknowledged;
        private final String commandId;
        private final String message;

        private CommandDispatchResult(boolean deviceOnline, boolean sent, boolean acknowledged, String commandId, String message) {
            this.deviceOnline = deviceOnline;
            this.sent = sent;
            this.acknowledged = acknowledged;
            this.commandId = commandId;
            this.message = message;
        }
        public static CommandDispatchResult offline() { return new CommandDispatchResult(false, false, false, null, "Device is offline"); }
        public static CommandDispatchResult acked(String commandId) { return new CommandDispatchResult(true, true, true, commandId, "Command acknowledged by device"); }
        public static CommandDispatchResult unconfirmed(String commandId, String msg) { return new CommandDispatchResult(true, true, false, commandId, msg); }
        public static CommandDispatchResult error(String msg) { return new CommandDispatchResult(true, false, false, null, msg); }

        public boolean isDeviceOnline() { return deviceOnline; }
        public boolean isSent() { return sent; }
        public boolean isAcknowledged() { return acknowledged; }
        public String getCommandId() { return commandId; }
        public String getMessage() { return message; }
    }
}
