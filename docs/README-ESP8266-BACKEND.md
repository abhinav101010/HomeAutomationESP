# ESP8266 + backend integration

## ESP firmware location
`HomeAutomationESPFile/ESP8266/HomeAutomationESP8266/HomeAutomationESP8266.ino`

NodeMCU firmware only. No ESP32 code added/modified. Android app was not modified.

## Arduino IDE setup
1. Install Arduino IDE and add ESP8266 Boards Manager package (`esp8266` by ESP8266 Community).
2. Select board: `NodeMCU 1.0 (ESP-12E Module)` (or your ESP8266 NodeMCU variant).
3. Install library: `ArduinoJson` 6.x (Library Manager).
4. Other required libraries ship with the ESP8266 core: ESP8266WiFi, ESP8266HTTPClient, WiFiClient, LittleFS.
5. Edit the central configuration block at the top of the `.ino`:
   - `API_BASE_URL` = `http://<Mac-LAN-IP>` (e.g. `http://192.168.1.10`)
   - `API_PORT` = `8080`
   - `BOOTSTRAP_KEY` must match backend `app.esp.bootstrap-key` / `ESP_BOOTSTRAP_KEY`.
   - Relay pins/levels and intervals are all in that block.

### Find the Mac's LAN IP
- System Settings → Network → Wi‑Fi → Details → TCP/IP → IPv4 address, or
- Terminal: `ipconfig getifaddr en0` (en0 is usually Wi‑Fi; try `en1` if needed).

The ESP must be on the same LAN. Do not use `localhost` from the device.

## Backend configuration
`backend/src/main/resources/application.properties`:
- `app.esp.bootstrap-key=${ESP_BOOTSTRAP_KEY:change-this-esp-bootstrap-key}`
- Set a real value, e.g.:
  ```bash
  export ESP_BOOTSTRAP_KEY='a-long-random-bootstrap-secret'
  export DB_URL=... DB_USERNAME=... DB_PASSWORD=... JWT_SECRET=...
  cd backend && ./gradlew bootRun
  ```

Database: existing Hibernate `ddl-auto=update` adds `d_device_key_hash` column to `hae_devices` automatically. No new table was created.

SQL equivalent if you need a manual migration:
```sql
ALTER TABLE hae_devices
  ADD COLUMN d_device_key_hash VARCHAR(100) NULL;
```

## ESP endpoint
`GET /api/esp/config/{deviceId}`
- Bootstrap: header `X-ESP-Bootstrap-Key` (rotates/invalidates prior key, returns new raw key once).
- Polling: header `X-ESP-Device-Key` (validates hash; no raw key returned).
- 404 unknown device, 401 invalid credentials. Authenticated only; never via user JWT.
- HTTP is acceptable only on a trusted development LAN. Use HTTPS for deployment outside that.

## Device ID
Firmware generates `ESP8266-<MAC-no-colons-uppercase>` from factory MAC at runtime (printed to Serial). Register this exact string as the Device ID in the Android app.

## Build/test status
See final response for exact commands and what was/wasn't executed (no Arduino CLI available in this environment, so ESP compile/hardware tests were not executed here).
