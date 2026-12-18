# HomeAutomationESP

Home automation system with ESP8266 NodeMCU firmware, Spring Boot backend, and Android app.

## Project structure

```
HomeAutomationESP/
├── .env.example                  # Local development environment template
├ .env                            # Local environment (create from .env.example, NOT committed)
├── dev-run.sh                    # Local backend runner (sources .env)
├── backend/                      # Spring Boot 3.x backend (Gradle)
│   ├── src/main/resources/
│   │   ├── application.properties          # Base config (env var references)
│   │   ├── application-local.properties    # Local profile defaults
│   │   └── application-prod.properties     # Production profile (env vars only)
│   └── build.gradle
├── HomeAutomationApp/            # Android app (Gradle Kotlin DSL)
├── HomeAutomationESPFile/        # ESP8266 NodeMCU firmware (Arduino/PlatformIO)
│   ├── src/main.cpp              # PlatformIO build source (includes secure OTA)
│   ├── include/ota_config.h      # Shared OTA constants and TLS trust anchor
│   ├── include/ota_update.h      # Shared HTTPS OTA helper
│   └── ESP8266/HomeAutomationESP8266/
│       └── HomeAutomationESP8266.ino
└── docs/OTA.md                   # Key generation, publishing and rollout guide
```

## Quick start: local development

### 1. Configure the backend environment

```bash
# Copy the example environment file
cp .env.example .env

# Edit .env with your local values (DB password, JWT secret, ESP bootstrap key)
# Then load it before running the backend:
set -a; source .env; set +a
```

### 2. Run the backend

```bash
# Using the helper script (recommended)
chmod +x dev-run.sh
./dev-run.sh

# Or manually
cd backend
./gradlew bootRun
```

The backend starts on the port configured by `SERVER_PORT` (default: `8080`, local profile: `18080`).

### 3. Android app

```bash
cd HomeAutomationApp
./gradlew :app:assembleDebug
```

The app connects to `http://127.0.0.1:8080/` by default (emulator). For a physical
device, override `BASE_URL` to your Mac's LAN IP (e.g. `http://192.168.1.10:8080/`).

### 4. ESP8266 firmware

Flash via Arduino IDE / PlatformIO. Put Wi-Fi credentials, `ESP_BOOTSTRAP_KEY`,
`FIRMWARE_VERSION` and the OTA public key in the gitignored
`HomeAutomationESPFile/include/secrets.h` (see `secrets.example.h`).
Config/relay sync remains plain HTTP on port 80; firmware updates use HTTPS with
strict certificate validation and no insecure fallback.

### 5. OTA firmware updates

See `docs/OTA.md` for signing-key generation, backend configuration, admin
upload/publish APIs, owner approval in Android, and device rollout details.

## Environment variables

See `.env.example` for the complete list of variables with descriptions and safe
placeholders. Actual `.env` is gitignored and must never be committed.

## Production

Production runs on Ubuntu 24.04 via systemd:
- Environment file: `/etc/homeautomation.env` (systemd `EnvironmentFile`)
- Do NOT modify this file from the repository
- Production secrets never enter the repository
