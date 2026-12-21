package com.freeutils.homeautomation.tcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.timeout.IdleStateHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.net.InetSocketAddress;

public class TcpChannelInitializer extends ChannelInitializer<SocketChannel> {
    private static final Logger log = LoggerFactory.getLogger(TcpChannelInitializer.class);

    private final DeviceConnectionManager connectionManager;
    private final TcpAuthenticationService authenticationService;
    private final TcpDeviceStateService deviceStateService;
    private final TcpCommandService commandService;
    private final ExecutorService authExecutor;
    private final ExecutorService dbExecutor;
    private final ObjectMapper objectMapper;
    private final int maxFrameLength;
    private final int authTimeoutSeconds;
    private final int idleTimeoutSeconds;
    private final int maxConnections;
    private final SslContext sslContext;
    private final AtomicInteger activeConnections = new AtomicInteger(0);
    private final TcpRateLimiter rateLimiter;

    public TcpChannelInitializer(DeviceConnectionManager connectionManager,
                                 TcpAuthenticationService authenticationService,
                                 TcpDeviceStateService deviceStateService,
                                 TcpCommandService commandService,
                                 ExecutorService authExecutor,
                                 ExecutorService dbExecutor,
                                 ObjectMapper objectMapper,
                                 int maxFrameLength,
                                 int authTimeoutSeconds,
                                 int idleTimeoutSeconds,
                                 int maxConnections,
                                 SslContext sslContext,
                                 TcpRateLimiter rateLimiter) {
        this.connectionManager = connectionManager;
        this.authenticationService = authenticationService;
        this.deviceStateService = deviceStateService;
        this.commandService = commandService;
        this.authExecutor = authExecutor;
        this.dbExecutor = dbExecutor;
        this.objectMapper = objectMapper;
        this.maxFrameLength = maxFrameLength;
        this.authTimeoutSeconds = authTimeoutSeconds;
        this.idleTimeoutSeconds = idleTimeoutSeconds;
        this.maxConnections = maxConnections;
        this.sslContext = sslContext;
        this.rateLimiter = rateLimiter;
    }

    @Override
    protected void initChannel(SocketChannel ch) {
        String ip = "unknown";
        if (ch.remoteAddress() instanceof InetSocketAddress) {
            InetSocketAddress a = (InetSocketAddress) ch.remoteAddress();
            if (a.getAddress() != null) {
                ip = a.getAddress().getHostAddress();
            }
        }
        int now = activeConnections.incrementAndGet();
        ch.closeFuture().addListener(f -> activeConnections.decrementAndGet());
        if (maxConnections > 0 && now > maxConnections) {
            log.warn("TCP connection rejected: maxConnections={} channel={} peer={}", maxConnections, ch.id(), ip);
            ch.close();
            return;
        }
        if (rateLimiter != null && !rateLimiter.allowConnection(ip)) {
            log.warn("TCP connection rejected: per-IP connection rate limit ip={} channel={}", ip, ch.id());
            ch.close();
            return;
        }

        log.info("TCP connection accepted channel={} peer={} tls={}", ch.id(), ip, sslContext != null);
        final String peerIp = ip;
        final boolean tls = sslContext != null;
        final io.netty.channel.Channel channel = ch;
        channel.closeFuture().addListener(f -> {
            String cause = f.cause() == null ? "normal" : f.cause().getClass().getSimpleName() + ": " + f.cause().getMessage();
            log.info("TCP connection closed channel={} peer={} tls={} authenticated={} cause={}",
                    channel.id(), peerIp, tls,
                    Boolean.TRUE.equals(channel.attr(DeviceConnectionManager.AUTHENTICATED_ATTR).get()), cause);
        });

        // TLS must be first so handshake completes before any application JSON is processed.
        if (sslContext != null) {
            io.netty.handler.ssl.SslHandler sslHandler = sslContext.newHandler(ch.alloc());
            sslHandler.setHandshakeTimeout(authTimeoutSeconds, TimeUnit.SECONDS);
            log.info("TLS handshake started channel={} peer={}", ch.id(), ip);
            sslHandler.handshakeFuture().addListener(f -> {
                if (f.isSuccess()) {
                    log.info("TLS handshake completed channel={} peer={} cipher={}",
                            ch.id(), peerIp, sslHandler.engine().getSession().getCipherSuite());
                } else {
                    Throwable cause = f.cause();
                    log.warn("TLS handshake failed channel={} peer={} errType={} err={}",
                            ch.id(), peerIp,
                            cause == null ? "unknown" : cause.getClass().getSimpleName(),
                            cause == null ? "unknown" : cause.getMessage());
                }
            });
            ch.pipeline().addLast("ssl", sslHandler);
        }

        ch.pipeline().addLast(new IdleStateHandler(idleTimeoutSeconds, 0, 0, TimeUnit.SECONDS));
        ch.pipeline().addLast(new LineBasedFrameDecoder(maxFrameLength, true, true));
        ch.pipeline().addLast(new StringDecoder(StandardCharsets.UTF_8));
        ch.pipeline().addLast(new TcpMessageDecoder(objectMapper));
        ch.pipeline().addLast(new TcpMessageEncoder(objectMapper));
        ch.pipeline().addLast(new TcpMessageHandler(connectionManager, authenticationService, deviceStateService,
                commandService, authExecutor, dbExecutor, objectMapper, rateLimiter, ip));

        // Auth timeout for unauthenticated connections (runs after TLS handshake progresses/bytes arrive).
        ch.eventLoop().schedule(() -> {
            if (ch.isActive() && !Boolean.TRUE.equals(ch.attr(DeviceConnectionManager.AUTHENTICATED_ATTR).get())) {
                ch.close();
            }
        }, authTimeoutSeconds, TimeUnit.SECONDS);
    }
}
