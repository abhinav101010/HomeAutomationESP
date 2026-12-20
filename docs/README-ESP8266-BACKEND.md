# ESP8266 + backend integration

## ESP8266 source location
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

## Backend environment configuration

The backend uses Spring Boot with environment-variable-driven configuration.
Sensitive values (database credentials, JWT secret, ESP bootstrap key) are **never**
hardcoded in source code.

### 1. Create a local `.env`

```bash
cp .env.example .env
# Edit .env with your local values
```

### 2. Run the backend locally

```bash
# Option A: using the helper script
chmod +x dev-run.sh
./dev-run.sh

# Option B: manual
set -a; source .env; set +a
cd backend
./gradlew bootRun
```

The local profile (`SPRING_PROFILES_ACTIVE=local`) connects to a locally installed
MySQL instance at `localhost:3306` using database `home_automation`.

### 3. Production (Ubuntu 24.04 Droplet)

Production uses the existing systemd setup:
- Backend directory: `/opt/HomeAutomationESP/backend`
- Environment file: `/etc/homeautomation.env` (systemd `EnvironmentFile`)
- systemd service: `homeautomation`
- Application JAR: `/opt/homeautomation/app.jar`
- MySQL database: `home_automation`, user: `ha_user`
- Public API base URL: `https://64.227.137.101`

Do **not** move production secrets into the repository. Do **not** overwrite
`/etc/homeautomation.env`. The production profile (`SPRING_PROFILES_ACTIVE=prod`)
reads all sensitive values from environment variables provided by systemd.

### Environment variables

| Variable | Description | Example |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Spring profile: `local` or `prod` | `local` |
| `DB_HOST` | MySQL host | `localhost` |
| `DB_PORT` | MySQL port | `3306` |
| `DB_NAME` | MySQL database name | `home_automation` |
| `DB_USERNAME` | MySQL username | `root` |
| `DB_PASSWORD` | MySQL password | *(no default)* |
| `DB_URL` | Full JDBC URL (overrides DB_HOST/PORT/NAME) | *(optional)* |
| `SERVER_PORT` | Spring Boot server port | `8080` |
| `JWT_SECRET` | JWT signing secret (min 32 bytes) | *(no default)* |
| `JWT_EXPIRATION_MS` | JWT expiration in ms | `86400000` |
| `ESP_BOOTSTRAP_KEY` | ESP device bootstrap shared secret | *(no default)* |

### Database
Existing Hibernate `ddl-auto=update` adds `d_device_key_hash` column to
`hae_devices` automatically. No new table was created.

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
The device generates `ESP8266-<MAC-no-colons-uppercase>` from the factory MAC at runtime (printed to Serial). Register this exact string as the Device ID in the Android app.

## Build/test status
Backend: `./gradlew test` → BUILD SUCCESSFUL
ESP compile: verified with arduino-cli + esp8266 core 3.1.2, ArduinoJson 6.21.5
