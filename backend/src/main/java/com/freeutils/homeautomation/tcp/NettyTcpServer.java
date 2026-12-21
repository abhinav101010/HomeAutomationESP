package com.freeutils.homeautomation.tcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Component
public class NettyTcpServer {
    private static final Logger log = LoggerFactory.getLogger(NettyTcpServer.class);

    private final DeviceConnectionManager connectionManager;
    private final TcpAuthenticationService authenticationService;
    private final TcpDeviceStateService deviceStateService;
    private final TcpCommandService commandService;
    private final ObjectMapper objectMapper;

    private final boolean enabled;
    private final int port;
    private final int maxFrameLength;
    private final int authTimeoutSeconds;
    private final int idleTimeoutSeconds;
    private final int maxConnections;
    private final boolean tlsEnabled;
    private final String certPath;
    private final String keyPath;
    private final int maxConnPerIpPerMin;
    private final int maxAuthFailPerIpPerMin;

    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private ExecutorService authExecutor;
    private ExecutorService dbExecutor;
    private Channel serverChannel;

    public NettyTcpServer(DeviceConnectionManager connectionManager,
                          TcpAuthenticationService authenticationService,
                          TcpDeviceStateService deviceStateService,
                          TcpCommandService commandService,
                          ObjectMapper objectMapper,
                          @Value("${app.tcp.enabled:true}") boolean enabled,
                          @Value("${app.tcp.port:8888}") int port,
                          @Value("${app.tcp.max-frame-length:1024}") int maxFrameLength,
                          @Value("${app.tcp.auth-timeout-seconds:15}") int authTimeoutSeconds,
                          @Value("${app.tcp.idle-timeout-seconds:90}") int idleTimeoutSeconds,
                          @Value("${app.tcp.max-connections:100000}") int maxConnections,
                          @Value("${app.tcp.tls-enabled:false}") boolean tlsEnabled,
                          @Value("${app.tcp.cert-path:}") String certPath,
                          @Value("${app.tcp.key-path:}") String keyPath,
                          @Value("${app.tcp.max-connections-per-ip-per-minute:120}") int maxConnPerIpPerMin,
                          @Value("${app.tcp.max-auth-failures-per-ip-per-minute:30}") int maxAuthFailPerIpPerMin) {
        this.connectionManager = connectionManager;
        this.authenticationService = authenticationService;
        this.deviceStateService = deviceStateService;
        this.commandService = commandService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.port = port;
        this.maxFrameLength = maxFrameLength;
        this.authTimeoutSeconds = authTimeoutSeconds;
        this.idleTimeoutSeconds = idleTimeoutSeconds;
        this.maxConnections = maxConnections;
        this.tlsEnabled = tlsEnabled;
        this.certPath = certPath;
        this.keyPath = keyPath;
        this.maxConnPerIpPerMin = maxConnPerIpPerMin;
        this.maxAuthFailPerIpPerMin = maxAuthFailPerIpPerMin;
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void start() throws InterruptedException {
        if (!enabled) {
            log.info("TCP server disabled (app.tcp.enabled=false)");
            return;
        }
        if (serverChannel != null) return;

        // Bounded executors: DB/auth work must never run on Netty event loops.
        authExecutor = new ThreadPoolExecutor(2, 8, 60, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(1000), new NamedThreadFactory("tcp-auth"));
        dbExecutor = new ThreadPoolExecutor(2, 8, 60, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(5000), new NamedThreadFactory("tcp-db"));

        SslContext sslContext = buildSslContextIfEnabled();
        TcpRateLimiter rateLimiter = new TcpRateLimiter(maxConnPerIpPerMin, maxAuthFailPerIpPerMin);

        bossGroup = new NioEventLoopGroup(1);
        workerGroup = new NioEventLoopGroup(); // default: 2*cores, non-blocking

        ServerBootstrap bootstrap = new ServerBootstrap();
        bootstrap.group(bossGroup, workerGroup)
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, 4096)
                .option(ChannelOption.SO_REUSEADDR, true)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK, new WriteBufferWaterMark(8 * 1024, 32 * 1024))
                .childHandler(new TcpChannelInitializer(connectionManager, authenticationService, deviceStateService,
                        commandService, authExecutor, dbExecutor, objectMapper,
                        maxFrameLength, authTimeoutSeconds, idleTimeoutSeconds, maxConnections, sslContext, rateLimiter));

        serverChannel = bootstrap.bind(port).sync().channel();
        log.info("Netty TCP server started on port={} tlsEnabled={} maxFrameLength={} authTimeoutSeconds={} idleTimeoutSeconds={} maxConnections={}",
                port, tlsEnabled, maxFrameLength, authTimeoutSeconds, idleTimeoutSeconds, maxConnections);
    }

    @PreDestroy
    public synchronized void stop() {
        log.info("Stopping Netty TCP server...");
        try {
            if (serverChannel != null) {
                serverChannel.close().syncUninterruptibly();
            }
        } finally {
            if (workerGroup != null) workerGroup.shutdownGracefully();
            if (bossGroup != null) bossGroup.shutdownGracefully();
            shutdownExecutor(authExecutor, "tcp-auth");
            shutdownExecutor(dbExecutor, "tcp-db");
            log.info("Netty TCP server stopped");
        }
    }

    private SslContext buildSslContextIfEnabled() {
        if (!tlsEnabled) {
            log.warn("TCP TLS is DISABLED (app.tcp.tls-enabled=false). Use only for trusted local testing.");
            return null;
        }
        if (certPath == null || certPath.isBlank() || keyPath == null || keyPath.isBlank()) {
            throw new IllegalStateException("TCP TLS enabled but app.tcp.cert-path/app.tcp.key-path is missing");
        }
        File certFile = new File(certPath);
        File keyFile = new File(keyPath);
        if (!certFile.isFile() || !certFile.canRead()) {
            throw new IllegalStateException("TCP TLS cert file is missing/unreadable: " + certFile.getAbsolutePath());
        }
        if (!keyFile.isFile() || !keyFile.canRead()) {
            throw new IllegalStateException("TCP TLS key file is missing/unreadable: " + keyFile.getAbsolutePath());
        }
        try {
            // The ESP8266 uses BearSSL with P-256/RSA-only EC support. Warn early if the
            // configured chain would be unusable for it (e.g. ECDSA P-384), but do not
            // change TLS behavior or fail startup for other clients.
            List<String> compatibilityIssues = TcpCertificateCompatibility.findIssues(certFile);
            if (!compatibilityIssues.isEmpty()) {
                log.warn("TCP certificate chain may not be usable by ESP8266 BearSSL (P-256/RSA only): {}",
                        compatibilityIssues);
            }

            // Certificate chain + private key are loaded from external files; never logged.
            SslContext context = SslContextBuilder.forServer(certFile, keyFile).build();
            log.info("TCP TLS context initialized from configured certificate/key files");
            return context;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize TCP TLS context: " + e.getClass().getSimpleName(), e);
        }
    }

    private void shutdownExecutor(ExecutorService executor, String name) {
        if (executor == null) return;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    static final class NamedThreadFactory implements java.util.concurrent.ThreadFactory {
        private final String prefix;
        private final java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger(1);
        NamedThreadFactory(String prefix) { this.prefix = prefix; }
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, prefix + "-" + n.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    }
}
