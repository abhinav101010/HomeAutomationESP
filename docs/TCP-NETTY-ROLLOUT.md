# TCP Netty (ESP Persistent Connection) - Local/Staging Notes

## Current status
- Netty TCP server is integrated in Spring Boot (`app.tcp.*`).
- ESP8266 persistent TCP client is integrated (`HomeAutomationESPFile/include/tcp_client.h`).
- Server-side TLS is supported in code via `SslContextBuilder` when `app.tcp.tls-enabled=true` and cert/key paths are configured.
- ESP client uses `WiFiClientSecure` with trust anchor (ISRG Root X1) and hostname (`TCP_SERVER_HOST`).

## Security notes
- Device AUTH uses existing permanent device key and BCrypt hash (`d_device_key_hash`). Raw key is not logged.
- ESP validates the server certificate chain against the configured trust anchor. This ESP8266 core does not enforce hostname/SAN matching, so use a dedicated certificate/CA for this TCP service and keep `TCP_SERVER_HOST` controlled by firmware configuration.
- Do not use `setInsecure()` or `trustAll` in ESP firmware. Simulator `trustAll` is for local self-signed tests only.

## Local TLS test (safe)
1. Generate a local cert for `localhost` (or your host) and keep key outside repo.
2. Run backend with:
   - `TCP_ENABLED=true`
   - `TCP_PORT=8888`
   - `TCP_TLS_ENABLED=true`
   - `TCP_CERT_PATH=/absolute/path/cert.pem`
   - `TCP_KEY_PATH=/absolute/path/key.pem`
3. For a real ESP test, use a cert chain trusted by ISRG Root X1 on the real domain name (production domain), not a self-signed cert.
4. For local-only plain TCP debugging, set `TCP_TLS_ENABLED=false` on backend and compile ESP with `-DTCP_USE_TLS=0`.

## Load/functional simulator (not production)

The simulator validates the server certificate by default (JVM default trust store) and verifies the
hostname/SAN. For a private/test CA or a self-signed test certificate, pass `--caFile`. Use
`--deviceKeyFile` instead of `--deviceKey` to keep the key out of shell history/process listings.
`--deviceId` sets the test device ID (multi-client runs append `-<index>`). `--functional` (or
`--durationSec=0`) runs AUTH -> HEARTBEAT -> RELAY_STATUS -> COMMAND_ACK and exits; otherwise it
stays connected and heartbeats for `--durationSec`. It exits 0 only when every client completes all
stages, 1 when any client fails, and 2 on usage/startup errors.

Example (local test CA, one device, full protocol exchange):

```
cd backend && ./gradlew -q classes && java -cp build/classes/java/main:build/resources/main \
  com.freeutils.homeautomation.tcp.sim.TcpDeviceSimulator \
  --host=localhost --port=8888 --tls=true \
  --caFile=/absolute/path/test-ca.pem \
  --deviceId=<test-device-id> --deviceKeyFile=/absolute/path/test-key.txt \
  --functional=true
```

Load example:

```
java -cp build/classes/java/main:build/resources/main \
  com.freeutils.homeautomation.tcp.sim.TcpDeviceSimulator \
  --host=127.0.0.1 --port=8888 --clients=100 --rampMs=2000 --durationSec=60 \
  --tls=true --caFile=/absolute/path/test-ca.pem \
  --deviceId=<test-device-id> --deviceKeyFile=/absolute/path/test-key.txt
```

`--trustAll` is local-only and disables certificate chain validation (hostname verification still
applies); never use it against production. Do not claim 100k support without measured results.

## Certificate compatibility (ESP8266 BearSSL)

The production chain captured for this domain is ECDSA P-384 throughout. ESP8266 core
3.30102.0's BearSSL default EC implementation only supports P-256 (and Curve25519); P-384/P-521
arithmetic is not linked in. OpenSSL/Java can process P-384, but the ESP cannot. This is a
certificate compatibility blocker, not a Netty/TLS-version defect: BearSSL supports TLS 1.2, and
the failure is not a version/cipher alert.

The backend logs a WARN at startup if the configured TCP chain contains a non-P-256 EC key (or a
non-RSA/non-EC key), only a leaf without intermediates, or a non-leaf-first chain. It does not
change TLS behavior or fail startup. Remediation requires reissuing the TCP certificate as ECDSA
P-256 (`secp256r1`) or RSA 2048 with the full chain, pointing `TCP_CERT_PATH`/`TCP_KEY_PATH` at
the new files, restarting, and verifying the leaf curve/chain before any ESP flash. No production
certificate replacement or deploy has been performed.
