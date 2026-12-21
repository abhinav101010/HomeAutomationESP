package com.freeutils.homeautomation.tcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.repository.DeviceRepository;
import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import java.io.File;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TcpProtocolIntegrationTest {

    static File certFile;
    static File keyFile;

    private EventLoopGroup serverBoss;
    private EventLoopGroup serverWorker;
    private ExecutorService authExec;
    private ExecutorService dbExec;
    private Channel serverChannel;
    private DeviceRepository deviceRepository;
    private DeviceConnectionManager connectionManager;
    private TcpCommandService commandService;
    private TcpDeviceStateService stateService;
    private TcpAuthenticationService authService;
    private ObjectMapper mapper;

    @BeforeAll
    static void certs() throws Exception {
        // Generate a throwaway self-signed cert at test time; no key material is checked in.
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        X500Name subject = new X500Name("CN=localhost");
        Date notBefore = new Date(System.currentTimeMillis() - 60_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 86_400_000L);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                subject, BigInteger.valueOf(System.currentTimeMillis()), notBefore, notAfter, subject, keyPair.getPublic());
        builder.addExtension(Extension.subjectAlternativeName, false,
                new GeneralNames(new GeneralName(GeneralName.dNSName, "localhost")));
        X509Certificate certificate = new JcaX509CertificateConverter().getCertificate(
                builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate())));

        certFile = Files.createTempFile("tcp-test-cert", ".pem").toFile();
        keyFile = Files.createTempFile("tcp-test-key", ".pem").toFile();
        certFile.deleteOnExit();
        keyFile.deleteOnExit();
        Files.writeString(certFile.toPath(), pem("CERTIFICATE", certificate.getEncoded()));
        Files.writeString(keyFile.toPath(), pem("PRIVATE KEY", keyPair.getPrivate().getEncoded()));
    }

    private static String pem(String label, byte[] der) {
        String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der);
        return "-----BEGIN " + label + "-----\n" + base64 + "\n-----END " + label + "-----\n";
    }

    @BeforeEach
    void setUp() throws Exception {
        mapper = new ObjectMapper();
        deviceRepository = mock(DeviceRepository.class);
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        connectionManager = new DeviceConnectionManager();
        authService = new TcpAuthenticationService(deviceRepository, encoder);
        stateService = new TcpDeviceStateService(deviceRepository);
        commandService = new TcpCommandService(connectionManager, mapper, 1000);

        Device dev = new Device();
        dev.setId(1L); dev.setUniqueId("ESP8266-TEST1"); dev.setOwnerId(1L); dev.setStatus("0000");
        dev.setDeviceKeyHash(encoder.encode("good-key"));
        when(deviceRepository.findByUniqueId("ESP8266-TEST1")).thenReturn(Optional.of(dev));
        when(deviceRepository.findByUniqueId(argThat(id -> id != null && !id.equals("ESP8266-TEST1")))).thenReturn(Optional.empty());
        when(deviceRepository.save(any(Device.class))).thenAnswer(inv -> inv.getArgument(0));

        authExec = new ThreadPoolExecutor(1,2,60,TimeUnit.SECONDS,new LinkedBlockingQueue<>(100), r -> new Thread(r,"t-auth"));
        dbExec = new ThreadPoolExecutor(1,2,60,TimeUnit.SECONDS,new LinkedBlockingQueue<>(100), r -> new Thread(r,"t-db"));

        SslContext serverSsl = SslContextBuilder.forServer(certFile, keyFile).build();
        TcpRateLimiter limiter = new TcpRateLimiter(1000, 1000);
        serverBoss = new NioEventLoopGroup(1);
        serverWorker = new NioEventLoopGroup(2);
        ServerBootstrap sb = new ServerBootstrap();
        sb.group(serverBoss, serverWorker)
          .channel(NioServerSocketChannel.class)
          .childHandler(new TcpChannelInitializer(connectionManager, authService, stateService, commandService,
                  authExec, dbExec, mapper, 1024, 2, 5, 100, serverSsl, limiter));
        serverChannel = sb.bind("127.0.0.1", 0).sync().channel();
    }

    @AfterEach
    void tearDown() {
        if (serverChannel != null) serverChannel.close().syncUninterruptibly();
        if (serverWorker != null) serverWorker.shutdownGracefully(0,0,TimeUnit.MILLISECONDS);
        if (serverBoss != null) serverBoss.shutdownGracefully(0,0,TimeUnit.MILLISECONDS);
        if (authExec != null) authExec.shutdownNow();
        if (dbExec != null) dbExec.shutdownNow();
    }

    private int port() { return ((InetSocketAddress) serverChannel.localAddress()).getPort(); }

    private static final class TestClient {
        final NioEventLoopGroup group = new NioEventLoopGroup(1);
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        Channel ch;

        void connect(int port, SslContext ssl, boolean withSsl) throws Exception {
            Bootstrap b = new Bootstrap();
            b.group(group).channel(NioSocketChannel.class).handler(new ChannelInitializer<SocketChannel>() {
                @Override protected void initChannel(SocketChannel ch) {
                    if (withSsl) ch.pipeline().addLast(ssl.newHandler(ch.alloc(), "localhost", port));
                    ch.pipeline().addLast(new LineBasedFrameDecoder(1024));
                    ch.pipeline().addLast(new StringDecoder(StandardCharsets.UTF_8));
                    ch.pipeline().addLast(new StringEncoder(StandardCharsets.UTF_8));
                    ch.pipeline().addLast(new SimpleChannelInboundHandler<String>() {
                        @Override protected void channelRead0(ChannelHandlerContext ctx, String msg) { lines.add(msg); }
                    });
                }
            });
            ch = b.connect("127.0.0.1", port).sync().channel();
            if (withSsl) {
                io.netty.handler.ssl.SslHandler h = ch.pipeline().get(io.netty.handler.ssl.SslHandler.class);
                h.handshakeFuture().sync();
            }
        }
        void send(String json) { ch.writeAndFlush(json + "\n"); }
        String read(long ms) throws Exception { return lines.poll(ms, TimeUnit.MILLISECONDS); }
        String readUntil(String contains, long ms) throws Exception {
            long deadline = System.currentTimeMillis() + ms;
            String last = null;
            while (System.currentTimeMillis() < deadline) {
                String line = lines.poll(100, TimeUnit.MILLISECONDS);
                if (line == null) continue;
                last = line;
                if (line.contains(contains)) return line;
            }
            return last;
        }
        void close() { if (ch!=null) ch.close().syncUninterruptibly(); group.shutdownGracefully(0,0,TimeUnit.MILLISECONDS); }

        void autoResponder(String deviceId) {
            Thread t = new Thread(() -> {
                try {
                    while (ch.isActive()) {
                        String line = lines.poll(500, TimeUnit.MILLISECONDS);
                        if (line == null) continue;
                        if (line.contains("\"type\":\"RELAY_COMMAND\"")) {
                            String cmdId = extract(line, "commandId");
                            send("{\"type\":\"COMMAND_ACK\",\"commandId\":\"" + cmdId + "\",\"success\":true}");
                            send("{\"type\":\"RELAY_STATUS\",\"deviceId\":\"" + deviceId + "\",\"relays\":\"1000\",\"messageId\":\"m-" + System.currentTimeMillis() + "\",\"commandId\":\"" + cmdId + "\"}");
                        }
                    }
                } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            }, "tcp-test-auto");
            t.setDaemon(true);
            t.start();
        }

        static String extract(String json, String field) {
            String needle = "\"" + field + "\":\"";
            int i = json.indexOf(needle);
            if (i < 0) return "";
            int s = i + needle.length();
            int e = json.indexOf('"', s);
            return e > s ? json.substring(s, e) : "";
        }
    }

    private SslContext clientSslTrusted() throws Exception {
        return SslContextBuilder.forClient().trustManager(certFile).build();
    }
    private SslContext clientSslUntrusted() throws Exception {
        return SslContextBuilder.forClient().build();
    }

    @Test
    void successfulTlsHandshakeAndAuth() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"good-key\"}");
            String resp = c.read(3000);
            assertNotNull(resp);
            assertTrue(resp.contains("\"type\":\"AUTH_ACK\""));
            assertTrue(resp.contains("\"success\":true"));
        } finally { c.close(); }
    }

    @Test
    void failedTlsHandshakeWithUntrustedClient() throws Exception {
        TestClient c = new TestClient();
        try {
            assertThrows(Exception.class, () -> c.connect(port(), clientSslUntrusted(), true));
        } finally { c.close(); }
    }

    @Test
    void invalidAuthRejected() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"bad-key\"}");
            String resp = c.read(3000);
            assertNotNull(resp);
            assertTrue(resp.contains("AUTH_ACK"));
            assertTrue(resp.contains("\"success\":false"));
            Thread.sleep(200);
            assertFalse(c.ch.isActive());
        } finally { c.close(); }
    }

    @Test
    void unauthenticatedStatusRejected() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"RELAY_STATUS\",\"deviceId\":\"ESP8266-TEST1\",\"relays\":\"1111\",\"messageId\":\"m1\"}");
            String resp = c.read(3000);
            assertNotNull(resp);
            // handler closes unauthenticated
            assertTrue(resp.contains("ERROR") || resp.contains("Unauthenticated") || resp.contains("AUTH") || resp == null);
        } finally { c.close(); }
    }

    @Test
    void heartbeatAck() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"good-key\"}");
            assertTrue(c.readUntil("AUTH_ACK", 3000).contains("\"success\":true"));
            c.send("{\"type\":\"HEARTBEAT\",\"deviceId\":\"ESP8266-TEST1\"}");
            String resp = c.readUntil("HEARTBEAT_ACK", 3000);
            assertNotNull(resp);
            assertTrue(resp.contains("HEARTBEAT_ACK"));
        } finally { c.close(); }
    }

    @Test
    void authenticatedRelayStatusUpdatesDatabaseAndSendsAck() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"good-key\"}");
            assertTrue(c.readUntil("AUTH_ACK", 3000).contains("\"success\":true"));
            c.send("{\"type\":\"RELAY_STATUS\",\"deviceId\":\"ESP8266-TEST1\",\"relays\":\"1010\",\"messageId\":\"m-status\"}");
            String resp = c.readUntil("COMMAND_ACK", 3000);
            assertNotNull(resp);
            assertTrue(resp.contains("COMMAND_ACK"));
            assertTrue(resp.contains("\"success\":true"));
            verify(deviceRepository, timeout(2000)).save(argThat(d -> "1010".equals(d.getStatus())));
        } finally { c.close(); }
    }

    @Test
    void logsFullConnectionLifecycleWithoutCredentials() throws Exception {
        Logger tlsLogger = (Logger) LoggerFactory.getLogger(TcpChannelInitializer.class);
        Logger handlerLogger = (Logger) LoggerFactory.getLogger(TcpMessageHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        tlsLogger.addAppender(appender);
        handlerLogger.addAppender(appender);

        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"good-key\"}");
            String resp = c.read(3000);
            assertNotNull(resp);
            assertTrue(resp.contains("\"success\":true"));

            c.close();
            assertTrue(awaitLog(appender, m -> m.contains("TCP connection closed")
                    && m.contains("authenticated=true"), 3000),
                    "expected authenticated close log");
            List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertTrue(messages.stream().anyMatch(m -> m.contains("TCP connection accepted") && m.contains("tls=true")));
            assertTrue(messages.stream().anyMatch(m -> m.contains("TLS handshake completed")));
            assertTrue(messages.stream().anyMatch(m -> m.contains("TCP AUTH parsed")
                    && m.contains("credentialsPresent=true")));
            assertTrue(messages.stream().anyMatch(m -> m.contains("TCP AUTH succeeded")));
            assertTrue(messages.stream().anyMatch(m -> m.contains("TCP session registered")));
            assertTrue(messages.stream().anyMatch(m -> m.contains("TCP connection closed")
                    && m.contains("authenticated=true")));
            assertTrue(messages.stream().noneMatch(m -> m.contains("good-key")),
                    "device key must never be logged");
        } finally {
            tlsLogger.detachAppender(appender);
            handlerLogger.detachAppender(appender);
        }
    }

    @Test
    void logsAuthFailureAndCloseWithoutCredentials() throws Exception {
        Logger tlsLogger = (Logger) LoggerFactory.getLogger(TcpChannelInitializer.class);
        Logger handlerLogger = (Logger) LoggerFactory.getLogger(TcpMessageHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        tlsLogger.addAppender(appender);
        handlerLogger.addAppender(appender);

        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"bad-key\"}");
            String resp = c.read(3000);
            assertNotNull(resp);
            assertTrue(resp.contains("\"success\":false"));

            c.close();
            assertTrue(awaitLog(appender, m -> m.contains("TCP connection closed")
                    && m.contains("authenticated=false"), 3000),
                    "expected unauthenticated close log");
            List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertTrue(messages.stream().anyMatch(m -> m.contains("TCP AUTH failed")
                    && m.contains("reason=authentication_failed")));
            assertTrue(messages.stream().anyMatch(m -> m.contains("TCP connection closed")
                    && m.contains("authenticated=false")));
            assertTrue(messages.stream().noneMatch(m -> m.contains("bad-key")),
                    "device key must never be logged");
        } finally {
            tlsLogger.detachAppender(appender);
            handlerLogger.detachAppender(appender);
        }
    }

    @Test
    void malformedJsonClosesConnection() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{not-json");
            assertNull(c.read(3000));
        } finally { c.close(); }
    }

    @Test
    void oversizedFrameClosesConnection() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            StringBuilder sb = new StringBuilder("{\"type\":\"AUTH\",\"deviceId\":\"");
            for (int i = 0; i < 2000; i++) sb.append('x');
            sb.append("\"}");
            c.send(sb.toString());
            assertNull(c.read(3000));
        } finally { c.close(); }
    }

    @Test
    void commandFlowAcksAndUpdatesStatus() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"good-key\"}");
            assertTrue(c.read(3000).contains("\"success\":true"));
            c.autoResponder("ESP8266-TEST1");
            TcpCommandService.CommandDispatchResult result = commandService.sendRelayCommand("ESP8266-TEST1", 1, "ON");
            assertTrue(result.isAcknowledged());
            assertEquals("1000", connectionManager.getSession("ESP8266-TEST1") != null ? "1000" : "");
            verify(deviceRepository, timeout(2000)).save(argThat(d -> "1000".equals(d.getStatus())));
        } finally { c.close(); }
    }

    @Test
    void duplicateSessionReplacesOldAndStaleStatusIgnored() throws Exception {
        TestClient old = new TestClient();
        TestClient fresh = new TestClient();
        try {
            old.connect(port(), clientSslTrusted(), true);
            old.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"good-key\"}");
            assertTrue(old.read(3000).contains("\"success\":true"));
            fresh.connect(port(), clientSslTrusted(), true);
            fresh.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"good-key\"}");
            assertTrue(fresh.read(3000).contains("\"success\":true"));
            Thread.sleep(100);
            assertFalse(old.ch.isActive());
            // stale channel close must not remove the newer session
            assertTrue(connectionManager.isDeviceOnline("ESP8266-TEST1"));
            assertEquals(1, connectionManager.getConnectedDeviceCount());
            // stale channel trying to write status must not update DB (channel already closed)
            clearInvocations(deviceRepository);
            old.ch.writeAndFlush("{\"type\":\"RELAY_STATUS\",\"deviceId\":\"ESP8266-TEST1\",\"relays\":\"1111\"}\n");
            Thread.sleep(200);
            verify(deviceRepository, never()).save(any());
        } finally { old.close(); fresh.close(); }
    }

    @Test
    void crossDeviceIdentitySpoofingRejected() throws Exception {
        TestClient c = new TestClient();
        try {
            c.connect(port(), clientSslTrusted(), true);
            c.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-TEST1\",\"deviceKey\":\"good-key\"}");
            assertTrue(c.readUntil("AUTH_ACK", 3000).contains("\"success\":true"));
            c.send("{\"type\":\"RELAY_STATUS\",\"deviceId\":\"ESP8266-OTHER\",\"relays\":\"1111\",\"messageId\":\"m2\"}");
            String resp = c.readUntil("ERROR", 3000);
            assertNotNull(resp);
            assertTrue(resp.contains("ERROR") || resp.contains("mismatch"));
            verify(deviceRepository, never()).save(any());
        } finally { c.close(); }
    }

    private static boolean awaitLog(ListAppender<ILoggingEvent> appender, Predicate<String> predicate, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            List<ILoggingEvent> snapshot;
            synchronized (appender.list) {
                snapshot = List.copyOf(appender.list);
            }
            boolean found = snapshot.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .anyMatch(predicate);
            if (found) {
                return true;
            }
            try {
                Thread.sleep(50L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }
}
