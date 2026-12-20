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
import org.junit.jupiter.api.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class TcpHardeningTest {

    @Test
    void rateLimiterEnforcesPerIpWindow() {
        TcpRateLimiter limiter = new TcpRateLimiter(2, 1);
        assertTrue(limiter.allowConnection("1.2.3.4"));
        assertTrue(limiter.allowConnection("1.2.3.4"));
        assertFalse(limiter.allowConnection("1.2.3.4"));
        assertTrue(limiter.allowConnection("5.6.7.8"));

        assertTrue(limiter.allowAuthFailure("1.2.3.4"));
        assertFalse(limiter.allowAuthFailure("1.2.3.4"));
    }

    @Test
    void authTimeoutClosesUnauthenticatedConnection() throws Exception {
        ServerFixture fixture = new ServerFixture(1, 100);
        try {
            RawClient c = new RawClient();
            c.connect(fixture.port());
            // No AUTH sent; server must close via auth timeout.
            assertTrue(c.awaitClose(2500));
        } finally {
            fixture.close();
        }
    }

    @Test
    void maxConnectionsRejectsSecondClient() throws Exception {
        ServerFixture fixture = new ServerFixture(15, 1);
        try {
            RawClient first = new RawClient();
            first.connect(fixture.port());
            first.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-HARD\",\"deviceKey\":\"good\"}");
            assertTrue(first.awaitAuthAck(2000));

            RawClient second = new RawClient();
            try {
                second.connect(fixture.port());
                second.send("{\"type\":\"AUTH\",\"deviceId\":\"ESP8266-HARD\",\"deviceKey\":\"good\"}");
                assertFalse(second.awaitAuthAck(1500));
            } finally {
                second.close();
                first.close();
            }
        } finally {
            fixture.close();
        }
    }

    private static final class RawClient {
        private final NioEventLoopGroup group = new NioEventLoopGroup(1);
        private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        private final CountDownLatch closed = new CountDownLatch(1);
        private Channel ch;

        void connect(int port) throws Exception {
            Bootstrap b = new Bootstrap();
            b.group(group).channel(NioSocketChannel.class).handler(new ChannelInitializer<SocketChannel>() {
                @Override protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(new LineBasedFrameDecoder(1024));
                    ch.pipeline().addLast(new StringDecoder(StandardCharsets.UTF_8));
                    ch.pipeline().addLast(new StringEncoder(StandardCharsets.UTF_8));
                    ch.pipeline().addLast(new SimpleChannelInboundHandler<String>() {
                        @Override protected void channelRead0(ChannelHandlerContext ctx, String msg) { lines.add(msg); }
                        @Override public void channelInactive(ChannelHandlerContext ctx) { closed.countDown(); }
                    });
                }
            });
            ch = b.connect("127.0.0.1", port).sync().channel();
        }

        void send(String json) { ch.writeAndFlush(json + "\n"); }

        boolean awaitAuthAck(long ms) throws Exception {
            String line = lines.poll(ms, TimeUnit.MILLISECONDS);
            return line != null && line.contains("AUTH_ACK") && line.contains("\"success\":true");
        }

        boolean awaitClose(long ms) throws Exception { return closed.await(ms, TimeUnit.MILLISECONDS); }

        void close() {
            if (ch != null) ch.close().syncUninterruptibly();
            group.shutdownGracefully(0, 0, TimeUnit.MILLISECONDS);
        }
    }

    private static final class ServerFixture implements AutoCloseable {
        private final EventLoopGroup boss = new NioEventLoopGroup(1);
        private final EventLoopGroup worker = new NioEventLoopGroup(2);
        private final ExecutorService authExec = Executors.newFixedThreadPool(2);
        private final ExecutorService dbExec = Executors.newFixedThreadPool(2);
        private final Channel serverChannel;

        ServerFixture(int authTimeoutSeconds, int maxConnections) throws Exception {
            DeviceRepository repo = mock(DeviceRepository.class);
            BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
            Device dev = new Device();
            dev.setId(1L);
            dev.setUniqueId("ESP8266-HARD");
            dev.setOwnerId(1L);
            dev.setStatus("0000");
            dev.setDeviceKeyHash(encoder.encode("good"));
            when(repo.findByUniqueId("ESP8266-HARD")).thenReturn(Optional.of(dev));
            when(repo.findByUniqueId(argThat(id -> !"ESP8266-HARD".equals(id)))).thenReturn(Optional.empty());
            when(repo.save(any(Device.class))).thenAnswer(inv -> inv.getArgument(0));

            DeviceConnectionManager connectionManager = new DeviceConnectionManager();
            TcpAuthenticationService authService = new TcpAuthenticationService(repo, encoder);
            TcpDeviceStateService stateService = new TcpDeviceStateService(repo);
            TcpCommandService commandService = new TcpCommandService(connectionManager, new ObjectMapper(), 500);

            ServerBootstrap sb = new ServerBootstrap();
            sb.group(boss, worker)
                    .channel(NioServerSocketChannel.class)
                    .childHandler(new TcpChannelInitializer(connectionManager, authService, stateService, commandService,
                            authExec, dbExec, new ObjectMapper(), 1024, authTimeoutSeconds, 30, maxConnections,
                            null, new TcpRateLimiter(1000, 1000)));
            serverChannel = sb.bind("127.0.0.1", 0).sync().channel();
        }

        int port() { return ((InetSocketAddress) serverChannel.localAddress()).getPort(); }

        @Override public void close() {
            serverChannel.close().syncUninterruptibly();
            worker.shutdownGracefully(0, 0, TimeUnit.MILLISECONDS);
            boss.shutdownGracefully(0, 0, TimeUnit.MILLISECONDS);
            authExec.shutdownNow();
            dbExec.shutdownNow();
        }
    }
}
