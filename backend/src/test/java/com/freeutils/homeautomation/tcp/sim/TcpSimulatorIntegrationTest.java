package com.freeutils.homeautomation.tcp.sim;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freeutils.homeautomation.entity.Device;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.tcp.DeviceConnectionManager;
import com.freeutils.homeautomation.tcp.TcpAuthenticationService;
import com.freeutils.homeautomation.tcp.TcpChannelInitializer;
import com.freeutils.homeautomation.tcp.TcpCommandService;
import com.freeutils.homeautomation.tcp.TcpDeviceStateService;
import com.freeutils.homeautomation.tcp.TcpRateLimiter;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.io.File;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * End-to-end test for {@link TcpDeviceSimulator} against a real Netty TLS server using a
 * dedicated test CA/leaf and a per-test device (no production credentials).
 */
class TcpSimulatorIntegrationTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    private static File caFile;
    private static File serverCertFile;
    private static File serverKeyFile;

    private ServerFixture fixture;
    private String deviceId;
    private String deviceKey;

    @BeforeAll
    static void createTestCertificates() throws Exception {
        KeyPair caKey = generateRsaKeyPair(2048);
        X500Name caName = new X500Name("CN=HomeAutomationESP Test CA");
        X509Certificate ca = buildCertificate(caName, caName, caKey, caKey, "SHA256withRSA",
                true, null);

        KeyPair leafKey = generateEcKeyPair("secp256r1");
        X500Name leafName = new X500Name("CN=localhost");
        X509Certificate leaf = buildCertificate(leafName, caName, leafKey, caKey, "SHA256withRSA",
                false, "localhost");

        caFile = writeCertificates("ca", ca);
        // Leaf first, then the issuing CA: a complete, leaf-first chain.
        serverCertFile = writeCertificates("server-chain", leaf, ca);
        serverKeyFile = writePrivateKey("server-key", leafKey.getPrivate());
    }

    @BeforeEach
    void setUp() throws Exception {
        deviceId = "SIM-" + UUID.randomUUID();
        deviceKey = UUID.randomUUID().toString();
        Device device = new Device();
        device.setId(1L);
        device.setUniqueId(deviceId);
        device.setOwnerId(1L);
        device.setStatus("0000");
        device.setDeviceKeyHash(new BCryptPasswordEncoder().encode(deviceKey));
        fixture = new ServerFixture(serverCertFile, serverKeyFile, device);
    }

    @AfterEach
    void tearDown() {
        fixture.close();
    }

    @Test
    void functionalSessionSucceedsWithCertificateValidation() throws Exception {
        TcpDeviceSimulator.SessionResult result = TcpDeviceSimulator.runOnce(
                "localhost", fixture.port(), true, caFile, false,
                deviceId, deviceKey, 0, 30, true);

        assertTrue(result.success(), "unexpected failure: " + result.getFailure());
        assertTrue(result.isTcpConnected());
        assertTrue(result.isTlsVerified());
        assertTrue(result.isAuthenticated());
        assertTrue(result.isAppOk());
        assertNull(result.getFailureStage());
    }

    @Test
    void untrustedCertificateIsRejected() throws Exception {
        // No --caFile: the private test CA is not in the JVM default trust store.
        TcpDeviceSimulator.SessionResult result = TcpDeviceSimulator.runOnce(
                "localhost", fixture.port(), true, null, false,
                deviceId, deviceKey, 0, 30, true);

        assertFalse(result.success());
        assertEquals(TcpDeviceSimulator.Stage.TLS, result.getFailureStage());
    }

    @Test
    void hostnameMismatchFailsTlsValidation() throws Exception {
        // The leaf SAN is localhost, so connecting via the IP must fail hostname verification.
        TcpDeviceSimulator.SessionResult result = TcpDeviceSimulator.runOnce(
                "127.0.0.1", fixture.port(), true, caFile, false,
                deviceId, deviceKey, 0, 30, true);

        assertFalse(result.success());
        assertEquals(TcpDeviceSimulator.Stage.TLS, result.getFailureStage());
    }

    @Test
    void cliFunctionalExitsZero() throws Exception {
        int exit = TcpDeviceSimulator.runCli(new String[]{
                "--host=localhost",
                "--port=" + fixture.port(),
                "--tls=true",
                "--caFile=" + caFile.getAbsolutePath(),
                "--clients=1",
                "--deviceId=" + deviceId,
                "--deviceKey=" + deviceKey,
                "--functional=true"
        });
        assertEquals(0, exit);
    }

    @Test
    void cliWrongKeyExitsNonZero() throws Exception {
        int exit = TcpDeviceSimulator.runCli(new String[]{
                "--host=localhost",
                "--port=" + fixture.port(),
                "--tls=true",
                "--caFile=" + caFile.getAbsolutePath(),
                "--clients=1",
                "--deviceId=" + deviceId,
                "--deviceKey=wrong-key",
                "--functional=true"
        });
        assertEquals(1, exit);
    }

    @Test
    void wrongKeyFailsAtAuthStage() throws Exception {
        TcpDeviceSimulator.SessionResult result = TcpDeviceSimulator.runOnce(
                "localhost", fixture.port(), true, caFile, false,
                deviceId, "wrong-key", 0, 30, true);

        assertFalse(result.success());
        assertEquals(TcpDeviceSimulator.Stage.AUTH, result.getFailureStage());
    }

    @Test
    void exitCodeIsNonZeroWhenAnyClientFails() throws Exception {
        TcpDeviceSimulator.SessionResult success = TcpDeviceSimulator.runOnce(
                "localhost", fixture.port(), true, caFile, false,
                deviceId, deviceKey, 0, 30, true);
        TcpDeviceSimulator.SessionResult failure = TcpDeviceSimulator.runOnce(
                "localhost", fixture.port(), true, caFile, false,
                deviceId, "wrong-key", 0, 30, true);

        assertTrue(success.success());
        assertFalse(failure.success());
        assertEquals(1, TcpDeviceSimulator.exitCode(List.of(success, failure)));
        assertEquals(0, TcpDeviceSimulator.exitCode(List.of(success)));
    }

    private static X509Certificate buildCertificate(X500Name subject, X500Name issuer,
                                                    KeyPair subjectKey, KeyPair issuerKey,
                                                    String signerAlgorithm, boolean isCa,
                                                    String dnsName) throws Exception {
        Date notBefore = new Date(System.currentTimeMillis() - 60_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 86_400_000L);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                issuer,
                new BigInteger(128, RANDOM),
                notBefore,
                notAfter,
                subject,
                subjectKey.getPublic());

        if (isCa) {
            builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
            builder.addExtension(Extension.keyUsage, true,
                    new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        }
        if (dnsName != null) {
            builder.addExtension(Extension.subjectAlternativeName, false,
                    new GeneralNames(new GeneralName(GeneralName.dNSName, dnsName)));
        }

        return new JcaX509CertificateConverter().getCertificate(builder.build(
                new JcaContentSignerBuilder(signerAlgorithm).build(issuerKey.getPrivate())));
    }

    private static KeyPair generateRsaKeyPair(int keySize) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(keySize);
        return generator.generateKeyPair();
    }

    private static KeyPair generateEcKeyPair(String curve) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(curve));
        return generator.generateKeyPair();
    }

    private static File writeCertificates(String label, X509Certificate... certificates) throws Exception {
        StringBuilder pem = new StringBuilder();
        for (X509Certificate certificate : certificates) {
            pem.append(pem("CERTIFICATE", certificate.getEncoded()));
        }
        return writePem(label, pem.toString());
    }

    private static File writePrivateKey(String label, java.security.PrivateKey key) throws Exception {
        return writePem(label, pem("PRIVATE KEY", key.getEncoded()));
    }

    private static File writePem(String label, String content) throws Exception {
        File file = File.createTempFile("sim-" + label, ".pem");
        file.deleteOnExit();
        Files.writeString(file.toPath(), content);
        return file;
    }

    private static String pem(String label, byte[] der) {
        String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der);
        return "-----BEGIN " + label + "-----\n" + base64 + "\n-----END " + label + "-----\n";
    }

    private static final class ServerFixture implements AutoCloseable {
        private final EventLoopGroup boss;
        private final EventLoopGroup worker;
        private final ExecutorService authExec;
        private final ExecutorService dbExec;
        private final Channel serverChannel;

        private ServerFixture(File certFile, File keyFile, Device device) throws Exception {
            DeviceRepository repository = mock(DeviceRepository.class);
            BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
            when(repository.findByUniqueId(device.getUniqueId()))
                    .thenReturn(Optional.of(device));
            when(repository.findByUniqueId(argThat(id -> id != null && !id.equals(device.getUniqueId()))))
                    .thenReturn(Optional.empty());
            when(repository.save(any(Device.class))).thenAnswer(invocation -> invocation.getArgument(0));

            DeviceConnectionManager connectionManager = new DeviceConnectionManager();
            TcpAuthenticationService authenticationService =
                    new TcpAuthenticationService(repository, encoder);
            TcpDeviceStateService stateService = new TcpDeviceStateService(repository);
            TcpCommandService commandService =
                    new TcpCommandService(connectionManager, new ObjectMapper(), 1000);

            boss = new NioEventLoopGroup(1);
            worker = new NioEventLoopGroup(2);
            authExec = Executors.newFixedThreadPool(2);
            dbExec = Executors.newFixedThreadPool(2);

            SslContext sslContext = SslContextBuilder.forServer(certFile, keyFile).build();
            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.group(boss, worker)
                    .channel(NioServerSocketChannel.class)
                    .childHandler(new TcpChannelInitializer(
                            connectionManager, authenticationService, stateService, commandService,
                            authExec, dbExec, new ObjectMapper(), 1024, 5, 30, 100,
                            sslContext, new TcpRateLimiter(1000, 1000)));
            serverChannel = bootstrap.bind("127.0.0.1", 0).sync().channel();
        }

        int port() {
            return ((InetSocketAddress) serverChannel.localAddress()).getPort();
        }

        @Override
        public void close() {
            serverChannel.close().syncUninterruptibly();
            worker.shutdownGracefully(0, 0, java.util.concurrent.TimeUnit.MILLISECONDS);
            boss.shutdownGracefully(0, 0, java.util.concurrent.TimeUnit.MILLISECONDS);
            authExec.shutdownNow();
            dbExec.shutdownNow();
        }
    }
}