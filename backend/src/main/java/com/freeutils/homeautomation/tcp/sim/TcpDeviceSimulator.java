package com.freeutils.homeautomation.tcp.sim;

import javax.net.ssl.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Simple TCP device simulator for local/staging load testing.
 * NOT for production. Supports optional TLS with trust-all for local self-signed tests only when explicitly enabled.
 */
public class TcpDeviceSimulator {
    public static void main(String[] args) throws Exception {
        String host = arg(args, "host", "127.0.0.1");
        int port = Integer.parseInt(arg(args, "port", "8888"));
        int clients = Integer.parseInt(arg(args, "clients", "100"));
        int rampMs = Integer.parseInt(arg(args, "rampMs", "1000"));
        int durationSec = Integer.parseInt(arg(args, "durationSec", "60"));
        int heartbeatSec = Integer.parseInt(arg(args, "heartbeatSec", "30"));
        boolean tls = Boolean.parseBoolean(arg(args, "tls", "false"));
        boolean trustAll = Boolean.parseBoolean(arg(args, "trustAll", "false"));
        String devicePrefix = arg(args, "devicePrefix", "SIM-ESP-");
        String deviceKey = arg(args, "deviceKey", "");

        if (deviceKey.isEmpty()) {
            throw new IllegalArgumentException("--deviceKey is required (use a test key, never a production key)");
        }
        if (trustAll && !tls) {
            throw new IllegalArgumentException("--trustAll is only meaningful with --tls=true");
        }
        System.out.println("Simulator host="+host+" port="+port+" clients="+clients+" tls="+tls+" trustAll="+trustAll);
        ExecutorService pool = Executors.newCachedThreadPool();
        AtomicLong ok = new AtomicLong();
        AtomicLong fail = new AtomicLong();
        CountDownLatch done = new CountDownLatch(clients);
        for (int i = 0; i < clients; i++) {
            final int idx = i;
            pool.submit(() -> {
                try {
                    runOne(host, port, tls, trustAll, devicePrefix + idx, deviceKey, durationSec, heartbeatSec);
                    ok.incrementAndGet();
                } catch (Exception e) {
                    fail.incrementAndGet();
                } finally { done.countDown(); }
            });
            if (rampMs > 0) Thread.sleep(Math.max(1, rampMs / Math.max(1, clients)));
        }
        done.await(durationSec + 30L, TimeUnit.SECONDS);
        pool.shutdownNow();
        System.out.println("RESULT success="+ok.get()+" failed="+fail.get()+" time="+Instant.now());
    }

    private static void runOne(String host, int port, boolean tls, boolean trustAll, String deviceId, String key, int durationSec, int heartbeatSec) throws Exception {
        Socket socket;
        if (tls) {
            SSLContext ctx = SSLContext.getInstance("TLS");
            if (trustAll) {
                ctx.init(null, new TrustManager[]{new X509TrustManager() {
                    public void checkClientTrusted(X509Certificate[] c, String a) {}
                    public void checkServerTrusted(X509Certificate[] c, String a) {}
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                }}, new SecureRandom());
            } else {
                ctx.init(null, null, new SecureRandom());
            }
            SSLSocketFactory f = ctx.getSocketFactory();
            SSLSocket s = (SSLSocket) f.createSocket();
            s.connect(new InetSocketAddress(host, port), 10000);
            s.startHandshake();
            socket = s;
        } else {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(host, port), 10000);
            socket = s;
        }
        try (socket) {
            socket.setSoTimeout(5000);
            BufferedWriter out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            send(out, "{\"type\":\"AUTH\",\"deviceId\":\""+deviceId+"\",\"deviceKey\":\""+key+"\"}");
            String authAck = in.readLine();
            if (authAck == null || !authAck.contains("\"success\":true")) throw new IOException("auth failed");
            send(out, "{\"type\":\"RELAY_STATUS\",\"deviceId\":\""+deviceId+"\",\"relays\":\"0000\",\"messageId\":\"boot-1\"}");
            long end = System.currentTimeMillis() + durationSec * 1000L;
            long nextHb = System.currentTimeMillis() + heartbeatSec * 1000L;
            while (System.currentTimeMillis() < end) {
                if (System.currentTimeMillis() >= nextHb) {
                    send(out, "{\"type\":\"HEARTBEAT\",\"deviceId\":\""+deviceId+"\"}");
                    nextHb = System.currentTimeMillis() + heartbeatSec * 1000L;
                }
                try {
                    String line = in.readLine();
                    if (line == null) break;
                    // respond to command if present
                    if (line.contains("RELAY_COMMAND")) {
                        String cmdId = extract(line, "commandId");
                        send(out, "{\"type\":\"COMMAND_ACK\",\"commandId\":\""+cmdId+"\",\"success\":true}");
                        send(out, "{\"type\":\"RELAY_STATUS\",\"deviceId\":\""+deviceId+"\",\"relays\":\"1000\",\"messageId\":\"m-"+System.currentTimeMillis()+"\",\"commandId\":\""+cmdId+"\"}");
                    }
                } catch (java.net.SocketTimeoutException ignored) { }
            }
        }
    }

    private static void send(BufferedWriter out, String json) throws IOException {
        out.write(json);
        out.write("\n");
        out.flush();
    }

    private static String extract(String json, String field) {
        String needle = "\"" + field + "\":\"";
        int i = json.indexOf(needle);
        if (i < 0) return "";
        int s = i + needle.length();
        int e = json.indexOf('"', s);
        return e > s ? json.substring(s, e) : "";
    }

    private static String arg(String[] args, String key, String def) {
        String prefix = "--" + key + "=";
        for (String a : args) if (a.startsWith(prefix)) return a.substring(prefix.length());
        return def;
    }
}
