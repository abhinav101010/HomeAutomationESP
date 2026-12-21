package com.freeutils.homeautomation.tcp.sim;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * TCP device simulator for local/staging load and protocol testing.
 *
 * <p>By default the client validates the server certificate against the JVM default trust
 * store and verifies the hostname. Pass {@code --caFile} to trust a private/test CA or a
 * self-signed test certificate. {@code --trustAll} is intentionally local-only, disables
 * certificate validation, and prints a warning; it must not be used against production.</p>
 *
 * <p>Each client reports the stage where it failed (TCP, TLS, AUTH, APP, HEARTBEAT, or CLOSE)
 * and the process exits nonzero if any client fails. Never pass a production device key here;
 * use a dedicated test device/key.</p>
 */
public final class TcpDeviceSimulator {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 5_000;
    private static final int MAX_PRINTED_FAILURES = 20;

    private TcpDeviceSimulator() {
    }

    public enum Stage { TCP, TLS, AUTH, APP, HEARTBEAT, CLOSE }

    public static final class SessionResult {
        private final String deviceId;
        private boolean tcpConnected;
        private boolean tlsVerified;
        private boolean authenticated;
        private boolean appOk;
        private Stage failureStage;
        private String failure;

        private SessionResult(String deviceId) {
            this.deviceId = deviceId;
        }

        boolean success() {
            return failureStage == null;
        }

        String getDeviceId() {
            return deviceId;
        }

        boolean isTcpConnected() {
            return tcpConnected;
        }

        boolean isTlsVerified() {
            return tlsVerified;
        }

        boolean isAuthenticated() {
            return authenticated;
        }

        boolean isAppOk() {
            return appOk;
        }

        Stage getFailureStage() {
            return failureStage;
        }

        String getFailure() {
            return failure;
        }
    }

    public static void main(String[] args) {
        int exitCode;
        try {
            exitCode = runCli(args);
        } catch (Exception e) {
            System.err.println("Simulator error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            exitCode = 2;
        }
        System.exit(exitCode);
    }

    static int runCli(String[] args) throws Exception {
        String host = arg(args, "host", "127.0.0.1");
            int port = Integer.parseInt(arg(args, "port", "8888"));
            int clients = Integer.parseInt(arg(args, "clients", "1"));
            int rampMs = Integer.parseInt(arg(args, "rampMs", "0"));
            int durationSec = Integer.parseInt(arg(args, "durationSec", "0"));
            int heartbeatSec = Integer.parseInt(arg(args, "heartbeatSec", "30"));
            boolean tls = Boolean.parseBoolean(arg(args, "tls", "false"));
            boolean trustAll = Boolean.parseBoolean(arg(args, "trustAll", "false"));
            boolean functional = Boolean.parseBoolean(arg(args, "functional", "false")) || durationSec <= 0;
            File caFile = optionalFile(args, "caFile");
            String deviceKey = arg(args, "deviceKey", "");
            String deviceKeyFile = arg(args, "deviceKeyFile", "");
            String deviceIdBase = arg(args, "deviceId", "");
            if (deviceKeyFile != null && !deviceKeyFile.isEmpty()) {
                deviceKey = new String(Files.readAllBytes(new File(deviceKeyFile).toPath()), StandardCharsets.UTF_8)
                        .trim();
            }
            if (deviceKey.isEmpty()) {
                throw new IllegalArgumentException(
                        "--deviceKey or --deviceKeyFile is required (use a test key, never a production key)");
            }
            final String key = deviceKey;
            final String baseDeviceId = deviceIdBase;
            if (caFile != null && trustAll) {
                throw new IllegalArgumentException("--caFile and --trustAll are mutually exclusive");
            }
            if (trustAll) {
                System.err.println("WARNING: --trustAll disables certificate validation; local tests only");
            }
            if (clients < 1) {
                throw new IllegalArgumentException("--clients must be >= 1");
            }
            if (heartbeatSec < 1) {
                throw new IllegalArgumentException("--heartbeatSec must be >= 1");
            }

            System.out.println("Simulator host=" + host + " port=" + port + " clients=" + clients
                    + " tls=" + tls + " caFile=" + (caFile == null ? "default-truststore" : caFile.getAbsolutePath())
                    + " functional=" + functional + " durationSec=" + durationSec);

            List<SessionResult> results = new CopyOnWriteArrayList<>();
            ExecutorService pool = Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "tcp-sim");
                t.setDaemon(true);
                return t;
            });
            CountDownLatch done = new CountDownLatch(clients);
            for (int i = 0; i < clients; i++) {
                final int idx = i;
                pool.submit(() -> {
                    String deviceId = baseDeviceId.isEmpty()
                            ? "SIM-" + idx + "-" + UUID.randomUUID()
                            : (clients == 1 ? baseDeviceId : baseDeviceId + "-" + idx);
                    try {
                        results.add(runOnce(host, port, tls, caFile, trustAll, deviceId, key,
                                functional ? 0 : durationSec, heartbeatSec, functional));
                    } catch (Exception e) {
                        SessionResult result = new SessionResult(deviceId);
                        result.failureStage = Stage.TCP;
                        result.failure = e.getClass().getSimpleName() + ": " + e.getMessage();
                        results.add(result);
                    } finally {
                        done.countDown();
                    }
                });
                if (rampMs > 0) {
                    Thread.sleep(Math.max(1, rampMs / Math.max(1, clients)));
                }
            }

            boolean completed = done.await(Math.max(30L, durationSec + 60L), TimeUnit.SECONDS);
            pool.shutdownNow();
            if (!completed) {
            System.err.println("ERROR: simulator timed out waiting for clients");
            return 1;
        }

            int success = 0;
            int tcp = 0;
            int tlsCount = 0;
            int authCount = 0;
            int appCount = 0;
            for (SessionResult r : results) {
                if (r.success()) {
                    success++;
                }
                if (r.isTcpConnected()) {
                    tcp++;
                }
                if (r.isTlsVerified()) {
                    tlsCount++;
                }
                if (r.isAuthenticated()) {
                    authCount++;
                }
                if (r.isAppOk()) {
                    appCount++;
                }
            }
            int failed = results.size() - success;
            int printed = 0;
            for (SessionResult r : results) {
                if (r.success()) {
                    continue;
                }
                if (printed++ >= MAX_PRINTED_FAILURES) {
                    System.out.println("... additional failures omitted");
                    break;
                }
                System.out.println("FAIL deviceId=" + r.getDeviceId() + " stage=" + r.getFailureStage()
                        + " message=" + r.getFailure());
            }
            System.out.println("STAGES tcp=" + tcp + " tls=" + tlsCount + " auth=" + authCount + " app=" + appCount
                    + " failed=" + failed);
            System.out.println("RESULT success=" + success + " failed=" + failed);
        return exitCode(results);
    }

    static int exitCode(List<SessionResult> results) {
        return results.stream().anyMatch(r -> !r.success()) ? 1 : 0;
    }

    /**
     * Runs one simulated device. When {@code functional} is true (or {@code durationSec <= 0}),
     * it completes the AUTH -> HEARTBEAT -> RELAY_STATUS -> COMMAND_ACK exchange and exits.
     * Otherwise it stays connected and heartbeats until {@code durationSec} elapses.
     */
    static SessionResult runOnce(String host, int port, boolean tls, File caFile, boolean trustAll,
                                String deviceId, String deviceKey, int durationSec, int heartbeatSec,
                                boolean functional) throws Exception {
        SessionResult result = new SessionResult(deviceId);
        Socket socket = null;
        Stage stage = Stage.TCP;
        Inbound inbound = new Inbound();
        ReaderThread reader = null;
        try {
            if (tls) {
                SSLContext ctx = buildSslContext(caFile, trustAll);
                stage = Stage.TLS;
                socket = createSslSocket(ctx, host, port);
                result.tcpConnected = true;
                result.tlsVerified = true;
            } else {
                Socket plain = new Socket();
                plain.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
                plain.setSoTimeout(READ_TIMEOUT_MS);
                socket = plain;
                result.tcpConnected = true;
            }

            BufferedWriter out = new BufferedWriter(
                    new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            reader = new ReaderThread(in, out, inbound, deviceId);
            reader.start();

            stage = Stage.AUTH;
            send(out, authMessage(deviceId, deviceKey));
            JsonNode authAck = inbound.await("AUTH_ACK", READ_TIMEOUT_MS);
            if (authAck == null || !authAck.path("success").asBoolean(false)) {
                result.failureStage = Stage.AUTH;
                result.failure = authAck == null
                        ? "No AUTH_ACK received"
                        : "AUTH_ACK rejected: " + authAck.path("reason").asText("unknown");
                return result;
            }
            result.authenticated = true;

            stage = Stage.APP;
            send(out, heartbeatMessage(deviceId));
            JsonNode heartbeatAck = inbound.await("HEARTBEAT_ACK", READ_TIMEOUT_MS);
            if (heartbeatAck == null) {
                result.failureStage = Stage.APP;
                result.failure = "No HEARTBEAT_ACK received";
                return result;
            }

            send(out, relayStatusMessage(deviceId, "0000", "boot-1"));
            JsonNode commandAck = inbound.await("COMMAND_ACK", READ_TIMEOUT_MS);
            if (commandAck == null || !commandAck.path("success").asBoolean(false)) {
                result.failureStage = Stage.APP;
                result.failure = commandAck == null
                        ? "No COMMAND_ACK received"
                        : "COMMAND_ACK not acknowledged: " + commandAck.path("reason").asText("unknown");
                return result;
            }
            result.appOk = true;

            if (functional || durationSec <= 0) {
                result.failureStage = null;
                return result;
            }

            long end = System.currentTimeMillis() + durationSec * 1000L;
            long nextHeartbeat = System.currentTimeMillis() + heartbeatSec * 1000L;
            while (System.currentTimeMillis() < end) {
                if (System.currentTimeMillis() >= nextHeartbeat) {
                    send(out, heartbeatMessage(deviceId));
                    nextHeartbeat = System.currentTimeMillis() + heartbeatSec * 1000L;
                    JsonNode ack = inbound.await("HEARTBEAT_ACK", READ_TIMEOUT_MS);
                    if (ack == null) {
                        result.failureStage = Stage.HEARTBEAT;
                        result.failure = "No HEARTBEAT_ACK during session";
                        return result;
                    }
                }
                if (reader.connectionLost()) {
                    result.failureStage = Stage.CLOSE;
                    result.failure = reader.closeReason() == null ? "connection lost" : reader.closeReason();
                    return result;
                }
                Thread.sleep(20L);
            }
            result.failureStage = null;
            return result;
        } catch (Exception e) {
            if (result.failureStage == null) {
                result.failureStage = stage;
                result.failure = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            return result;
        } finally {
            if (reader != null) {
                reader.interrupt();
            }
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
    }

    private static SSLContext buildSslContext(File caFile, boolean trustAll) throws Exception {
        SSLContext ctx = SSLContext.getInstance("TLS");
        if (trustAll) {
            ctx.init(null, new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }}, new SecureRandom());
            return ctx;
        }
        if (caFile == null) {
            // Default JVM trust store (public CAs).
            ctx.init(null, null, new SecureRandom());
            return ctx;
        }
        if (!caFile.isFile()) {
            throw new IOException("CA file not found: " + caFile.getAbsolutePath());
        }
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        Collection<? extends Certificate> certs = CertificateFactory.getInstance("X.509")
                .generateCertificates(new FileInputStream(caFile));
        int index = 0;
        for (Certificate cert : certs) {
            if (cert instanceof X509Certificate x509) {
                trustStore.setCertificateEntry("ca-" + (index++), x509);
            }
        }
        if (index == 0) {
            throw new IOException("No certificates found in CA file: " + caFile.getAbsolutePath());
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);
        ctx.init(null, tmf.getTrustManagers(), new SecureRandom());
        return ctx;
    }

    private static SSLSocket createSslSocket(SSLContext ctx, String host, int port) throws IOException {
        SSLSocket socket = (SSLSocket) ctx.getSocketFactory().createSocket();
        socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        socket.setSoTimeout(READ_TIMEOUT_MS);
        // Enforce hostname/SAN verification, not just chain trust.
        SSLParameters params = socket.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        socket.setSSLParameters(params);
        socket.startHandshake();
        return socket;
    }

    private static final class ReaderThread extends Thread {
        private final BufferedReader in;
        private final BufferedWriter out;
        private final Inbound inbound;
        private final String deviceId;
        private volatile boolean connectionLost;
        private volatile String closeReason;

        private ReaderThread(BufferedReader in, BufferedWriter out, Inbound inbound, String deviceId) {
            super("tcp-sim-reader");
            setDaemon(true);
            this.in = in;
            this.out = out;
            this.inbound = inbound;
            this.deviceId = deviceId;
        }

        boolean connectionLost() {
            return connectionLost;
        }

        String closeReason() {
            return closeReason;
        }

        @Override
        public void run() {
            try {
                String line;
                while ((line = in.readLine()) != null) {
                    JsonNode node;
                    try {
                        node = MAPPER.readTree(line);
                    } catch (Exception e) {
                        continue;
                    }
                    String type = node.path("type").asText();
                    if ("RELAY_COMMAND".equals(type)) {
                        String commandId = node.path("commandId").asText("");
                        int relay = node.path("relay").asInt(0);
                        String state = node.path("state").asText("");
                        boolean valid = relay >= 1 && relay <= 4
                                && ("ON".equals(state) || "OFF".equals(state));
                        send(out, commandAck(commandId, valid));
                        if (valid) {
                            StringBuilder status = new StringBuilder("0000");
                            status.setCharAt(relay - 1, "ON".equals(state) ? '1' : '0');
                            send(out, relayStatus(deviceId, status.toString(),
                                    "m-" + System.currentTimeMillis(), commandId));
                        }
                    } else {
                        inbound.offer(node);
                    }
                }
                closeReason = "server closed the connection (EOF)";
            } catch (Exception e) {
                closeReason = e.getClass().getSimpleName() + ": " + e.getMessage();
            } finally {
                connectionLost = true;
            }
        }
    }

    private static final class Inbound {
        private final BlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();

        void offer(JsonNode node) {
            queue.add(node);
        }

        JsonNode await(String type, long timeoutMs) throws InterruptedException {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (true) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    return null;
                }
                JsonNode node = queue.poll(remaining, TimeUnit.MILLISECONDS);
                if (node == null) {
                    return null;
                }
                if (type.equals(node.path("type").asText())) {
                    return node;
                }
                // Unexpected message (e.g. an extra ack): drop it and keep waiting.
            }
        }
    }

    private static void send(BufferedWriter out, String json) throws IOException {
        synchronized (out) {
            out.write(json);
            out.write("\n");
            out.flush();
        }
    }

    private static String authMessage(String deviceId, String deviceKey) throws Exception {
        return MAPPER.writeValueAsString(Map.of(
                "type", "AUTH",
                "deviceId", deviceId,
                "deviceKey", deviceKey));
    }

    private static String heartbeatMessage(String deviceId) throws Exception {
        return MAPPER.writeValueAsString(Map.of(
                "type", "HEARTBEAT",
                "deviceId", deviceId));
    }

    private static String relayStatusMessage(String deviceId, String relays, String messageId) throws Exception {
        return MAPPER.writeValueAsString(Map.of(
                "type", "RELAY_STATUS",
                "deviceId", deviceId,
                "relays", relays,
                "messageId", messageId));
    }

    private static String commandAck(String commandId, boolean success) throws Exception {
        return MAPPER.writeValueAsString(Map.of(
                "type", "COMMAND_ACK",
                "commandId", commandId,
                "success", success));
    }

    private static String relayStatus(String deviceId, String relays, String messageId, String commandId)
            throws Exception {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "RELAY_STATUS");
        message.put("deviceId", deviceId);
        message.put("relays", relays);
        message.put("messageId", messageId);
        if (commandId != null && !commandId.isEmpty()) {
            message.put("commandId", commandId);
        }
        return MAPPER.writeValueAsString(message);
    }

    private static String arg(String[] args, String key, String def) {
        String prefix = "--" + key + "=";
        for (String a : args) {
            if (a.startsWith(prefix)) {
                return a.substring(prefix.length());
            }
        }
        return def;
    }

    private static File optionalFile(String[] args, String key) {
        String value = arg(args, key, "");
        if (value.isEmpty()) {
            return null;
        }
        File file = new File(value);
        if (!file.isFile()) {
            throw new IllegalArgumentException("File not found: " + file.getAbsolutePath());
        }
        return file;
    }
}