package com.freeutils.homeautomation.tcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.timeout.IdleState;
import io.netty.handler.timeout.IdleStateEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

public class TcpMessageHandler extends SimpleChannelInboundHandler<TcpMessage> {
    private static final Logger log = LoggerFactory.getLogger(TcpMessageHandler.class);

    private final DeviceConnectionManager connectionManager;
    private final TcpAuthenticationService authenticationService;
    private final TcpDeviceStateService deviceStateService;
    private final TcpCommandService commandService;
    private final ExecutorService authExecutor;
    private final ExecutorService dbExecutor;
    private final ObjectMapper objectMapper;
    private final TcpRateLimiter rateLimiter;
    private final String remoteIp;

    public TcpMessageHandler(DeviceConnectionManager connectionManager,
                             TcpAuthenticationService authenticationService,
                             TcpDeviceStateService deviceStateService,
                             TcpCommandService commandService,
                             ExecutorService authExecutor,
                             ExecutorService dbExecutor,
                             ObjectMapper objectMapper,
                             TcpRateLimiter rateLimiter,
                             String remoteIp) {
        this.connectionManager = connectionManager;
        this.authenticationService = authenticationService;
        this.deviceStateService = deviceStateService;
        this.commandService = commandService;
        this.authExecutor = authExecutor;
        this.dbExecutor = dbExecutor;
        this.objectMapper = objectMapper;
        this.rateLimiter = rateLimiter;
        this.remoteIp = remoteIp;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, TcpMessage msg) {
        if (msg == null || msg.getType() == null) {
            writeAndClose(ctx, TcpMessage.error("Invalid message"));
            return;
        }
        String type = msg.getType().trim().toUpperCase();
        log.info("TCP application message channel={} peer={} type={} deviceId={}",
                ctx.channel().id(), remoteIp, msg.getType(), safe(msg.getDeviceId()));
        switch (type) {
            case TcpProtocol.AUTH -> handleAuth(ctx, msg);
            case TcpProtocol.HEARTBEAT -> handleHeartbeat(ctx);
            case TcpProtocol.RELAY_STATUS -> handleRelayStatus(ctx, msg);
            case TcpProtocol.COMMAND_ACK -> handleCommandAck(ctx, msg);
            default -> {
                if (!isAuthenticated(ctx)) {
                    writeAndClose(ctx, TcpMessage.error("Unauthenticated"));
                } else {
                    ctx.writeAndFlush(TcpMessage.error("Unsupported message type"));
                }
            }
        }
    }

    private void handleAuth(ChannelHandlerContext ctx, TcpMessage msg) {
        if (isAuthenticated(ctx)) {
            ctx.writeAndFlush(TcpMessage.authAck(true, sessionDeviceId(ctx), null));
            return;
        }
        final String deviceId = safe(msg.getDeviceId());
        final String deviceKey = msg.getDeviceKey(); // never log
        log.info("TCP AUTH parsed channel={} peer={} deviceId={} credentialsPresent={}",
                ctx.channel().id(), remoteIp, deviceId, deviceKey != null && !deviceKey.isBlank());
        if (deviceId.isEmpty() || deviceKey == null || deviceKey.isBlank()) {
            log.warn("TCP AUTH rejected channel={} peer={} deviceId={} reason=missing_credentials",
                    ctx.channel().id(), remoteIp, deviceId);
            writeAndClose(ctx, TcpMessage.authAck(false, deviceId, "Missing credentials"));
            return;
        }
        try {
            authExecutor.submit(() -> {
                boolean ok;
                try {
                    ok = authenticationService.authenticate(deviceId, deviceKey);
                } catch (Exception e) {
                    log.warn("TCP auth error deviceId={} channel={} errType={}", deviceId, ctx.channel().id(),
                            e.getClass().getSimpleName());
                    ok = false;
                }
                boolean finalOk = ok;
                ctx.executor().execute(() -> {
                    if (!ctx.channel().isActive()) return;
                    if (!finalOk) {
                        log.warn("TCP AUTH failed deviceId={} channel={} reason=authentication_failed",
                                deviceId, ctx.channel().id());
                        if (rateLimiter != null && !rateLimiter.allowAuthFailure(remoteIp)) {
                            log.warn("TCP auth failure rate limit exceeded ip={} deviceId={} channel={}",
                                    remoteIp, deviceId, ctx.channel().id());
                            ctx.close();
                            return;
                        }
                        writeAndClose(ctx, TcpMessage.authAck(false, deviceId, "Authentication failed"));
                        return;
                    }
                    // prevent duplicate auth race: only first successful auth binds
                    String existing = sessionDeviceId(ctx);
                    if (existing != null && !existing.equals(deviceId)) {
                        log.warn("TCP AUTH rejected deviceId={} channel={} reason=session_already_bound",
                                deviceId, ctx.channel().id());
                        writeAndClose(ctx, TcpMessage.authAck(false, deviceId, "Session already bound"));
                        return;
                    }
                    connectionManager.registerAuthenticated(deviceId, ctx.channel());
                    log.info("TCP AUTH succeeded deviceId={} channel={} peer={}", deviceId, ctx.channel().id(), remoteIp);
                    log.info("TCP session registered deviceId={} channel={} peer={}",
                            deviceId, ctx.channel().id(), remoteIp);
                    ctx.writeAndFlush(TcpMessage.authAck(true, deviceId, null));
                    syncCurrentStatus(ctx, deviceId);
                });
            });
        } catch (RejectedExecutionException rex) {
            log.warn("TCP AUTH rejected deviceId={} channel={} reason=server_busy",
                    deviceId, ctx.channel().id());
            writeAndClose(ctx, TcpMessage.authAck(false, deviceId, "Server busy"));
        }
    }

    private void handleHeartbeat(ChannelHandlerContext ctx) {
        if (!isAuthenticated(ctx)) {
            writeAndClose(ctx, TcpMessage.error("Unauthenticated"));
            return;
        }
        touch(ctx);
        ctx.writeAndFlush(TcpMessage.heartbeatAck());
    }

    private void handleRelayStatus(ChannelHandlerContext ctx, TcpMessage msg) {
        if (!isAuthenticated(ctx)) {
            writeAndClose(ctx, TcpMessage.error("Unauthenticated"));
            return;
        }
        touch(ctx);
        String sessionDeviceId = sessionDeviceId(ctx);
        String payloadDeviceId = safe(msg.getDeviceId());
        String relays = safe(msg.getRelays());
        String messageId = safe(msg.getMessageId());
        String commandId = safe(msg.getCommandId()); // optional correlation

        if (sessionDeviceId == null || !sessionDeviceId.equals(payloadDeviceId)) {
            log.warn("TCP deviceId mismatch session={} payload={} channel={}", sessionDeviceId, payloadDeviceId, ctx.channel().id());
            writeAndClose(ctx, TcpMessage.error("Device ID mismatch"));
            return;
        }
        if (!TcpProtocol.isValidRelayStatus(relays)) {
            ctx.writeAndFlush(TcpMessage.commandAck(messageId.isEmpty() ? null : messageId, false, "Invalid relay status"));
            return;
        }
        try {
            dbExecutor.submit(() -> {
                boolean updated;
                try {
                    // Only update if this channel is still the current authenticated session.
                    if (!connectionManager.isCurrentSession(sessionDeviceId, ctx.channel())) {
                        updated = false;
                    } else {
                        updated = deviceStateService.updateRelayStatus(sessionDeviceId, relays);
                    }
                } catch (Exception e) {
                    log.warn("TCP relay status update failed deviceId={} err={}", sessionDeviceId, e.toString());
                    updated = false;
                }
                if (!commandId.isEmpty()) {
                    commandService.completeAck(commandId, updated, sessionDeviceId);
                }
                boolean finalUpdated = updated;
                ctx.executor().execute(() -> {
                    if (ctx.channel().isActive() && connectionManager.isCurrentSession(sessionDeviceId, ctx.channel())) {
                        ctx.writeAndFlush(TcpMessage.commandAck(messageId.isEmpty() ? null : messageId, finalUpdated,
                                finalUpdated ? null : "Status update failed"));
                    }
                });
            });
        } catch (RejectedExecutionException rex) {
            ctx.writeAndFlush(TcpMessage.commandAck(messageId.isEmpty() ? null : messageId, false, "Server busy"));
        }
    }

    private void handleCommandAck(ChannelHandlerContext ctx, TcpMessage msg) {
        if (!isAuthenticated(ctx)) {
            writeAndClose(ctx, TcpMessage.error("Unauthenticated"));
            return;
        }
        touch(ctx);
        String sessionDeviceId = sessionDeviceId(ctx);
        // Only accept ACKs from the current authenticated session for this device.
        if (sessionDeviceId == null || !connectionManager.isCurrentSession(sessionDeviceId, ctx.channel())) {
            return;
        }
        String commandId = safe(msg.getCommandId());
        if (!commandId.isEmpty()) {
            commandService.completeAck(commandId, Boolean.TRUE.equals(msg.getSuccess()), sessionDeviceId);
        }
    }

    /**
     * Push authoritative DB relay status after every successful AUTH. Fire-and-forget:
     * no ACK is required and no request is blocked on this sync.
     */
    private void syncCurrentStatus(ChannelHandlerContext ctx, String deviceId) {
        try {
            dbExecutor.submit(() -> {
                String status;
                try {
                    status = deviceStateService.getRelayStatus(deviceId);
                } catch (Exception e) {
                    log.warn("TCP SYNC_STATUS lookup failed deviceId={} errType={}", deviceId, e.getClass().getSimpleName());
                    return;
                }
                if (status == null) {
                    log.warn("TCP SYNC_STATUS skipped deviceId={} reason=missing_or_invalid_status", deviceId);
                    return;
                }
                final String syncStatus = status;
                ctx.executor().execute(() -> {
                    if (ctx.channel().isActive() && connectionManager.isCurrentSession(deviceId, ctx.channel())) {
                        log.info("TCP SYNC_STATUS sent deviceId={} channel={} status={}", deviceId, ctx.channel().id(), syncStatus);
                        ctx.writeAndFlush(TcpMessage.syncStatus(syncStatus));
                    }
                });
            });
        } catch (RejectedExecutionException rex) {
            log.warn("TCP SYNC_STATUS skipped deviceId={} reason=server_busy", deviceId);
        }
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof IdleStateEvent e) {
            if (e.state() == IdleState.READER_IDLE) {
                log.warn("TCP idle timeout closing channel={} deviceId={}", ctx.channel().id(), sessionDeviceId(ctx));
                ctx.close();
                return;
            }
        }
        super.userEventTriggered(ctx, evt);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        connectionManager.removeChannel(ctx.channel());
        ctx.fireChannelInactive();
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.warn("TCP channel error channel={} deviceId={} errType={}", ctx.channel().id(), sessionDeviceId(ctx), cause.getClass().getSimpleName());
        ctx.close();
    }

    private boolean isAuthenticated(ChannelHandlerContext ctx) {
        return Boolean.TRUE.equals(ctx.channel().attr(DeviceConnectionManager.AUTHENTICATED_ATTR).get())
                && sessionDeviceId(ctx) != null;
    }

    private String sessionDeviceId(ChannelHandlerContext ctx) {
        return ctx.channel().attr(DeviceConnectionManager.DEVICE_ID_ATTR).get();
    }

    private void touch(ChannelHandlerContext ctx) {
        String deviceId = sessionDeviceId(ctx);
        if (deviceId != null) {
            DeviceSession s = connectionManager.getSession(deviceId);
            if (s != null && s.getChannel() == ctx.channel()) s.touch();
        }
    }

    private void writeAndClose(ChannelHandlerContext ctx, Object msg) {
        ctx.writeAndFlush(msg).addListener(f -> ctx.close());
    }

    private static String safe(String v) { return v == null ? "" : v.trim(); }
}
