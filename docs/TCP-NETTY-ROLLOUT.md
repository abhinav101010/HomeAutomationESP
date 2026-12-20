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

## Load simulator (not production)
Run:
`cd backend && ./gradlew -q classes && java -cp build/classes/java/main:build/resources/main com.freeutils.homeautomation.tcp.sim.TcpDeviceSimulator --host=127.0.0.1 --port=8888 --clients=100 --rampMs=2000 --durationSec=60 --tls=false --deviceKey=<test-key>`

Do not claim 100k support without measured results.
