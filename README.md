# HomeAutomationESP

[![Backend Deploy](https://github.com/abhinav101010/HomeAutomationESP/actions/workflows/deploy-backend.yml/badge.svg)](https://github.com/abhinav101010/HomeAutomationESP/actions/workflows/deploy-backend.yml)

An end-to-end home automation system for controlling 4-channel relay devices built on ESP8266 (NodeMCU). It includes ESP8266 firmware, a Spring Boot backend (REST + Netty TCP/TLS), and a native Android app.

> **Safety note:** This project can switch mains-powered loads through relay hardware. Treat all wiring, enclosure, and installation work as electrical work. Disconnect power before wiring, use properly rated relays/power supplies, and follow local electrical codes. Do not expose device-control services or OTA endpoints to the public internet without understanding the security implications.

## Table of Contents

- [Project Overview](#project-overview)
- [Features](#features)
- [System Architecture](#system-architecture)
- [Communication Flow](#communication-flow)
- [Technology Stack](#technology-stack)
- [Repository Structure](#repository-structure)
- [Hardware Requirements](#hardware-requirements)
- [Development Setup](#development-setup)
  - [ESP8266 Firmware (PlatformIO)](#esp8266-firmware-platformio)
  - [Spring Boot Backend](#spring-boot-backend)
  - [Android Application](#android-application)
- [Device Configuration and Provisioning](#device-configuration-and-provisioning)
- [TCP Protocol](#tcp-protocol)
- [OTA Firmware Updates](#ota-firmware-updates)
  - [ArduinoOTA (PlatformIO / terminal)](#arduinoota-platformio--terminal)
  - [ElegantOTA (browser)](#elegantota-browser)
- [API Documentation](#api-documentation)
- [Database](#database)
- [Security](#security)
- [Deployment](#deployment)
- [Troubleshooting](#troubleshooting)
- [Future Improvements](#future-improvements)
- [License](#license)

## Project Overview

HomeAutomationESP lets a user register and control physical relay channels from an Android phone. The Android app talks to a Spring Boot backend over REST APIs (JWT-authenticated). The backend persists device state in MySQL and forwards real-time relay commands to the ESP8266 over a persistent authenticated TCP connection (Netty, TLS configurable). The ESP8266 applies relay state to GPIO pins and reports the authoritative device status back to the backend.

**Main components:**

| Component | Role |
|---|---|
| **Android app** (`HomeAutomationApp/`) | User login/registration, device management, 4-switch control UI, local pin/favorite sorting. Calls backend REST APIs. |
| **Spring Boot backend** (`backend/`) | Owns user/device data, authenticates users (JWT) and ESP devices (hashed device keys), exposes REST APIs, runs a Netty TCP server for persistent ESP sessions, dispatches relay commands and records status. |
| **ESP8266 firmware** (`HomeAutomationESPFile/`) | Connects to Wi-Fi, fetches device config from backend HTTP endpoint, maintains an outbound persistent TCP connection for real-time commands/heartbeats/status, drives 4 relay GPIOs (active-low). Supports ArduinoOTA and ElegantOTA for LAN firmware updates. |
| **Physical relays** | 4-channel relay module wired to NodeMCU GPIOs; switches connected loads. |

## Features

### Implemented (verified in source)

- **User accounts (Android + backend):** register/login with phone, email, name, password; JWT-based API authentication (`/api/auth/*`).
- **Device management:** add/list/get/update/delete devices owned by the authenticated user; device stores name, unique ID, Wi-Fi SSID/password (for the ESP), and 4-bit relay status.
- **4-channel relay control:** Android sends `ON`/`OFF` per relay (1–4). Backend validates ownership/input, persists the desired status first, then forwards the command over TCP when the device is online. API returns delivery/acknowledgement state.
- **Real-time device connectivity:** backend tracks authenticated TCP sessions per device; device list/detail responses include a computed `online` flag.
- **Persistent ESP TCP connection (Netty):** ESP connects outbound to the backend TCP server, authenticates with a device key, sends heartbeats, receives relay commands, publishes relay status, and receives `SYNC_STATUS` after auth.
- **TLS for TCP (configurable):** backend supports TLS (`app.tcp.tls-enabled` + cert/key files). ESP8266 firmware supports TLS (`TCP_USE_TLS`, default `1`) with a compiled-in ISRG Root X1 trust anchor; TLS is used for the TCP device channel.
- **ESP device provisioning/authentication:** bootstrap key provisions/rotates a device key (hash stored in DB, raw key returned once). A dedicated HTTP device key is issued for HTTP config polling. Device keys are BCrypt-hashed server-side.
- **HTTP config polling (ESP):** ESP polls `GET /api/esp/config/{deviceId}` with `X-ESP-Device-Key` (normal) or `X-ESP-Bootstrap-Key` (provision/recovery) to obtain SSID/password/status/device key material; applies status locally.
- **Relay status synchronization:** backend is authoritative for desired status; ESP reports actual status via `RELAY_STATUS`; backend pushes `SYNC_STATUS` after TCP auth so devices catch up after reconnect.
- **Automatic reconnect/heartbeat:** ESP uses exponential backoff reconnect and periodic heartbeats; backend enforces idle/auth timeouts and rate limits.
- **ArduinoOTA (LAN):** ESP8266 firmware includes ArduinoOTA, enabled only after Wi-Fi connects and only when `OTA_PASSWORD` is non-empty. PlatformIO `[env:nodemcuv2-ota]` supports `espota` upload.
- **ElegantOTA (LAN, browser):** ESP8266 firmware serves an authenticated browser OTA portal at `/update` (port 80, HTTP Basic Auth) when `ELEGANTOTA_PASSWORD` is non-empty. Coexists with ArduinoOTA in the same build.
- **Android device pinning:** pin/unpin devices locally (SharedPreferences) with A–Z/Z–A sort for pinned devices; pinned devices sort above unpinned. App-side only (not sent to backend).
- **Wi-Fi fallback/recovery (ESP):** firmware cycles saved and fallback Wi-Fi credentials and retries with backoff.

### Not implemented / requires confirmation

- **End-to-end application-layer encryption of relay commands:** not implemented (transport security is TLS for TCP when enabled).
- **Push notifications / real-time Android updates:** not implemented; app refreshes via API calls / swipe refresh.
- **Multi-user device sharing / roles beyond owner:** not implemented (devices have a single `ownerId`).
- **Public OTA exposure:** not supported/safe by design here; OTA is intended for trusted LAN use only.
- **Automatic DB migrations framework:** no Flyway/Liquibase config found; `spring.jpa.hibernate.ddl-auto=update` is configured and one manual SQL cleanup script exists under `backend/src/main/resources/db/cleanup/`.

## System Architecture

```mermaid
flowchart LR
    subgraph Phone["Android App"]
        A[HomeAutomation Android\nLogin / Devices / Relays]
    end

    subgraph Backend["Spring Boot Backend"]
        R[REST API\nJWT auth\n/api/auth, /api/devices]
        N[Netty TCP Server\n:8888 (TLS optional)\nDevice sessions]
        DB[(MySQL\nhae_users, hae_devices)]
        R <--> DB
        N <--> DB
        R -->|dispatch command| N
    end

    subgraph DeviceNet["LAN / Internet"]
        E[ESP8266 NodeMCU\nWi-Fi STA\nHTTP config poll\nTCP client]
        REL[4-Channel Relay Module\nActive-low GPIO]
    end

    A -->|HTTPS/HTTP REST| R
    E -->|HTTP GET /api/esp/config/{deviceId}\nX-ESP-Device-Key or Bootstrap key| R
    E ==>|Outbound persistent TCP\nAUTH/HEARTBEAT/STATUS| N
    N ==>|RELAY_COMMAND / SYNC_STATUS| E
    E -->|GPIO ON/OFF| REL
    REL -. state .-> E
```

**Responsibilities:**

- **Android app:** authenticates the user, displays owned devices and online state, issues relay commands, manages device CRUD. Stores JWT/session locally (encrypted SharedPreferences).
- **Backend REST:** validates JWT, enforces device ownership, persists desired relay status, returns command dispatch/ack result.
- **Backend TCP (Netty):** accepts ESP connections, authenticates device keys (BCrypt hash lookup), tracks current session per device, sends relay commands and post-auth `SYNC_STATUS`, receives heartbeats/status/acks, updates DB status.
- **ESP8266:** owns Wi-Fi connection, local config storage (LittleFS), relay GPIO output, and the authoritative device-side status report. Polls HTTP config for provisioning/Wi-Fi/status sync and keeps a TCP session for low-latency control.
- **MySQL:** stores users and devices (including hashed device keys and relay status string).

## Communication Flow

1. **ESP boots and connects to Wi-Fi.** It tries saved credentials first, then fallback credentials (from firmware config/secrets), cycling with backoff.
2. **ESP obtains configuration.** It calls `GET /api/esp/config/{deviceId}`. First-time/bootstrap uses `X-ESP-Bootstrap-Key`; normal polling uses `X-ESP-Device-Key`. Backend returns SSID/password/status and may rotate/issue keys.
3. **ESP establishes a TCP connection.** It opens an outbound connection to `TCP_SERVER_HOST:TCP_SERVER_PORT` (TLS when `TCP_USE_TLS=1`).
4. **ESP authenticates.** It sends an `AUTH` JSON line with `deviceId` and `deviceKey`.
5. **Backend registers the session.** On valid key hash match, backend replies `AUTH_ACK` (success) and pushes `SYNC_STATUS` with the DB relay status.
6. **User toggles a relay in Android.** Android calls `POST /api/devices/{id}/relays` with `{relay, state}`.
7. **Backend forwards the command.** It persists desired status, then (if device is online) sends `RELAY_COMMAND` over the device TCP session and waits for a command acknowledgement (timeout configurable).
8. **ESP applies relay state.** It validates the command, updates GPIO outputs (active-low), publishes `RELAY_STATUS`, and sends `COMMAND_ACK`.
9. **Backend/Android reflect state.** Backend stores reported relay status and completes the pending command; Android shows the API result and refreshed device state.

```mermaid
sequenceDiagram
    autonumber
    participant User as Android App
    participant API as Spring Boot REST API
    participant DB as MySQL
    participant TCP as Netty TCP Server
    participant ESP as ESP8266
    participant Relay as Relay GPIOs

    ESP->>ESP: Connect to Wi-Fi (saved/fallback)
    ESP->>API: GET /api/esp/config/{deviceId}\nX-ESP-Device-Key or Bootstrap key
    API->>DB: Load/validate device, issue/validate keys
    API-->>ESP: Config (ssid/password/status/deviceKey?)

    ESP->>TCP: TCP connect (TLS optional)
    ESP->>TCP: AUTH {deviceId, deviceKey}
    TCP->>DB: BCrypt deviceKeyHash validation
    TCP-->>ESP: AUTH_ACK {success:true}
    TCP-->>ESP: SYNC_STATUS {relays:"0000"}

    User->>API: POST /api/devices/{id}/relays {relay:1,state:"ON"} (JWT)
    API->>DB: Persist desired relay status
    API->>TCP: Dispatch command to online session
    TCP-->>ESP: RELAY_COMMAND {commandId,relay,state}
    ESP->>Relay: Set GPIO (active-low)
    ESP-->>TCP: RELAY_STATUS {deviceId,relays,messageId,commandId}
    ESP-->>TCP: COMMAND_ACK {commandId,success}
    TCP->>DB: Update stored relay status / complete ack
    TCP-->>API: Command ack result
    API-->>User: API response (sent/acknowledged/status)
```

## Technology Stack

| Area | Technology (verified) |
|---|---|
| MCU | ESP8266 / NodeMCU 1.0 (ESP-12E target in PlatformIO) |
| Firmware build | PlatformIO (`platform = espressif8266`, `board = nodemcuv2`, `framework = arduino`) |
| Firmware language | C++ / Arduino (`src/main.cpp`) |
| Firmware libraries | ArduinoJson 6.21.5, ESP8266 core libs (ESP8266WiFi, ESP8266HTTPClient, ESP8266WebServer, ArduinoOTA, LittleFS, WiFiClient/WiFiClientSecure), ElegantOTA ^4.0.0 |
| Backend | Spring Boot 3.4.5, Java 17 (Gradle toolchain) |
| Backend networking | Spring Web, Netty 4.1.118.Final (TCP server) |
| Backend security/data | Spring Security, JJWT 0.12.6, Spring Data JPA, MySQL Connector/J, H2 (tests) |
| Database | MySQL (configured via env; local profile defaults to `home_automation`) |
| Android | Android Gradle Plugin 9.5.3, compile/target SDK 37 (per project config), minSdk 24, Java 11 |
| Android UI/libs | AndroidX AppCompat/Material/ConstraintLayout/RecyclerView/SwipeRefreshLayout, Retrofit 2.11.0, Okhttp 4.12.0, Gson converter, Security Crypto |
| CI/CD | GitHub Actions (`deploy-backend.yml`) deploying backend JAR over SSH |

## Repository Structure

```text
HomeAutomationESP/
├── .github/workflows/
│   └── deploy-backend.yml          # Build backend and deploy JAR to droplet via SSH
├── backend/                        # Spring Boot backend
│   ├── build.gradle                # Gradle build (Java 17, Spring Boot 3.4.5, Netty)
│   ├── src/main/java/com/freeutils/homeautomation/
│   │   ├── HomeAutomationApplication.java
│   │   ├── config/SecurityConfig.java
│   │   ├── controller/             # Auth, Device, DeviceCommand, ESP config controllers
│   │   ├── dto/                    # Request/response DTOs
│   │   ├── entity/                 # JPA entities (User, Device)
│   │   ├── repository/             # Spring Data repositories
│   │   ├── security/               # JWT + ESP header auth filters/services
│   │   ├── service/                # Business logic (auth/device/esp/commands)
│   │   └── tcp/                    # Netty server, protocol, handlers, command/session services
│   └── src/main/resources/
│       ├── application.properties  # Base config (env-driven)
│       ├── application-local.properties
│       ├── application-prod.properties
│       └── db/cleanup/V1__remove_legacy_ota_tables.sql
├── HomeAutomationApp/              # Android app (Gradle)
│   ├── app/build.gradle.kts        # Android config (BASE_URL BuildConfig)
│   └── app/src/main/java/com/freeutils/homeautomation/
│       ├── network/                # Retrofit ApiService, AuthInterceptor, DTOs
│       ├── model/                  # Device/User models
│       ├── repository/             # Auth/Device repositories
│       ├── ui/                     # Fragments/adapters (home, all devices)
│       ├── util/                   # SessionManager, PinManager
│       └── *Activity.java          # Login/Register/Home/Device form activities
├── HomeAutomationESPFile/          # ESP8266 firmware (PlatformIO)
│   ├── platformio.ini              # nodemcuv2 / nodemcuv2-local / nodemcuv2-ota
│   ├── src/main.cpp                # Active firmware (PlatformIO)
│   ├── include/
│   │   ├── secrets.example.h       # Template (copy to secrets.h locally)
│   │   ├── secrets.h               # Local secrets (gitignored; do not commit)
│   │   ├── tcp_client.h            # ESP TCP client/state machine
│   │   └── tcp_config.h            # TCP/TLS/OTA compile-time config
│   └── ESP8266/HomeAutomationESP8266/HomeAutomationESP8266.ino  # Legacy reference (deprecated)
├── docs/
│   ├── README-ESP8266-BACKEND.md   # ESP/backend integration notes
│   └── TCP-NETTY-ROLLOUT.md        # TCP/TLS rollout and simulator notes
├── .env.example                    # Local backend env template
├── dev-run.sh                      # Loads .env and runs backend (local profile)
└── README.md                       # This file
```

## Hardware Requirements

### Required

- **ESP8266 NodeMCU** (firmware targets `nodemcuv2` / ESP-12E style module in PlatformIO).
- **4-channel relay module** (active-low assumed by firmware defaults).
- **Stable 5V power supply** sized for NodeMCU + relay coil load (do not power relays from weak USB sources without checking current requirements).
- **USB data cable** for initial serial flashing.
- **Wi-Fi network** reachable by the ESP (and by the backend host as configured).

### Relay / GPIO mapping (firmware defaults)

Defined in `HomeAutomationESPFile/src/main.cpp`:

| Logical relay | NodeMCU pin | GPIO | Active level |
|---:|---|---:|---|
| 1 | D1 | GPIO5 | ON = LOW (`RELAY_ON_LEVEL`) |
| 2 | D4 | GPIO2 | ON = LOW |
| 3 | D6 | GPIO12 | ON = LOW |
| 4 | D7 | GPIO13 | ON = LOW |

**Notes / cautions:**

- The firmware initializes all relays to **OFF** before setting pins as outputs (to reduce startup chatter).
- Relay modules are commonly active-low, but variants exist. Confirm your module’s logic and `RELAY_ON_LEVEL`/`RELAY_OFF_LEVEL` before connecting loads.
- **D4 (GPIO2)** is a boot-sensitive ESP8266 pin. The code sets it to OFF early, but keep boot-strap constraints in mind when wiring.
- If using mains voltage, use proper isolation, fusing, clearances, and an enclosure. This repository does not provide electrical safety certification.

## Development Setup

### Prerequisites

- **Git**
- **Python + PlatformIO** (`pio`) for firmware builds/uploads
- **Java 17** (backend Gradle toolchain)
- **MySQL** (local development) or access to a configured MySQL instance
- **Android Studio** (or compatible Android toolchain) for the Android app

> Do not commit real secrets. Use `.env` (backend) and `HomeAutomationESPFile/include/secrets.h` (firmware) locally; both are gitignored.

### ESP8266 Firmware (PlatformIO)

The active firmware is `HomeAutomationESPFile/src/main.cpp` (PlatformIO). The `.ino` under `HomeAutomationESPFile/ESP8266/...` is kept as a legacy reference/deprecated copy.

#### 1) Create local firmware secrets

```bash
cd HomeAutomationESPFile
cp include/secrets.example.h include/secrets.h
```

Edit `include/secrets.h` locally (do **not** commit it). Required/important values:

- `FALLBACK_WIFI_SSID` / `FALLBACK_WIFI_PASSWORD`: fallback Wi-Fi credentials (optional but recommended)
- `ESP_BOOTSTRAP_KEY`: must match backend `ESP_BOOTSTRAP_KEY` / `app.esp.bootstrap-key`
- `OTA_PASSWORD`: required for ArduinoOTA (empty disables ArduinoOTA)
- `ELEGANTOTA_PASSWORD`: required for ElegantOTA browser portal (empty disables ElegantOTA)

Example (placeholders only):

```cpp
#define FALLBACK_WIFI_SSID "YOUR_WIFI_SSID"
#define FALLBACK_WIFI_PASSWORD "YOUR_WIFI_PASSWORD"
#define ESP_BOOTSTRAP_KEY "REPLACE_WITH_BOOTSTRAP_KEY"
#define OTA_PASSWORD "REPLACE_WITH_STRONG_OTA_PASSWORD"
#define ELEGANTOTA_PASSWORD "REPLACE_WITH_STRONG_ELEGANTOTA_PASSWORD"
```

#### 2) Review firmware configuration

Key settings (see `src/main.cpp` / `include/tcp_config.h`):

- `API_BASE_URL` (default: `http://homeautomationesp.freeutils.store`)
- `API_HTTP_PORT` (`0` = scheme default; set `8080` for direct backend access without reverse proxy)
- `API_CONFIG_PATH_PREFIX` (`/api/esp/config/`)
- `TCP_SERVER_HOST` / `TCP_SERVER_PORT` (default: `homeautomationesp.freeutils.store:8888`)
- `TCP_USE_TLS` (default: `1`)
- Relay pins/active levels and polling/retry timing constants

#### 3) Build

```bash
cd HomeAutomationESPFile
pio run -e nodemcuv2
pio run -e nodemcuv2-local
pio run -e nodemcuv2-ota
```

#### 4) Initial USB flash (first time / recovery)

```bash
cd HomeAutomationESPFile
pio run -e nodemcuv2 -t upload
pio device monitor -b 115200
```

If your serial port is not auto-detected, set `upload_port` / `monitor_port` in `platformio.ini` or pass PlatformIO upload/monitor port options.

### Spring Boot Backend

#### 1) Configure local environment

```bash
cp .env.example .env
```

Edit `.env` with local values. Important variables (from `.env.example` / `application.properties`):

- `SPRING_PROFILES_ACTIVE` (local default: `local`)
- `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` (or `DB_URL`)
- `SERVER_PORT`
- `JWT_SECRET` (must be strong; >= 32 bytes for HS256)
- `JWT_EXPIRATION_MS`
- `ESP_BOOTSTRAP_KEY` (must match ESP firmware)

Optional TCP settings (defaults shown in `application.properties`):

- `TCP_ENABLED` (default `true`)
- `TCP_PORT` (default `8888`)
- `TCP_IDLE_SECONDS` (default `120`)
- `TCP_AUTH_TIMEOUT_SECONDS` (default `10`)
- `TCP_MAX_CONNECTIONS` (default `200`)
- `TCP_TLS_ENABLED` (default `false`)
- `TCP_CERT_PATH`, `TCP_KEY_PATH` (required when TCP TLS is enabled)

#### 2) Run locally

```bash
./dev-run.sh
```

`dev-run.sh` loads `.env` (if present), sets `SPRING_PROFILES_ACTIVE` (default `local`), then runs `./gradlew bootRun` in `backend/`.

Manual run (equivalent):

```bash
set -a; source .env; set +a
cd backend
./gradlew bootRun
```

Local profile notes (`application-local.properties`):

- JDBC URL defaults to local MySQL `home_automation` on `localhost:3306`
- `server.port=18080` (local profile)
- SQL logging enabled (`spring.jpa.show-sql=true`)

#### 3) Build JAR / tests

```bash
cd backend
./gradlew clean test
./gradlew bootJar
```

### Android Application

Project path: `HomeAutomationApp/`

#### 1) Configure backend base URL

The app uses `BuildConfig.BASE_URL` (Retrofit base URL) defined in `HomeAutomationApp/app/build.gradle.kts`:

```kotlin
buildConfigField("String", "BASE_URL", "\"https://64.227.137.101/\"")
```

Change it for your environment:

- **Android emulator -> backend on same machine:** `http://10.0.2.2:18080/` (when using local profile port `18080`) or your chosen local port
- **Physical device on same LAN:** `http://<YOUR_MACHINE_LAN_IP>:18080/` (or deployed backend URL)

The app currently sets `android:usesCleartextTraffic="true"` in `AndroidManifest.xml`, which allows HTTP for local/dev setups. Prefer HTTPS for non-local environments.

#### 2) Build / install (debug)

```bash
cd HomeAutomationApp
./gradlew :app:assembleDebug
```

Or open `HomeAutomationApp/` in Android Studio and run the `app` configuration on an emulator/device.

#### 3) App usage (high level)

- Register a user, then log in.
- Add a device (name, unique ID, Wi-Fi SSID/password).
- Open device details/switches and toggle relays.
- Use the pin UI to keep important devices at the top (local-only).


## Device Configuration and Provisioning

### ESP8266 runtime configuration

- **Device ID** is generated on boot from the ESP MAC address (`generateDeviceId()` in `main.cpp`) using a numeric MAC-derived value (prefix currently empty).
- **Local persistence:** config is stored in LittleFS (`/esp_config.json`) with temp/backup write protection.
- **Saved fields:** `ssid`, `password`, `deviceKey`, `d_status` (relay status string).
- **Wi-Fi behavior:** tries saved Wi-Fi first, then fallback Wi-Fi, then cycles with retry/backoff. On successful Wi-Fi connect, config fetch is marked pending.
- **Config polling:** `GET {API_BASE_URL}[:API_HTTP_PORT]/api/esp/config/{deviceId}` every `POLL_INTERVAL_MS` (default 10000 ms) and immediately after Wi-Fi (re)connect.

### Backend device registration / config model

The backend stores devices in `hae_devices` (JPA entity `Device`):

- `d_name`, `d_unique_id` (unique), `d_ssid`, `d_pass`, `d_owner`, `d_status` (`0000` default)
- `d_device_key_hash` (BCrypt hash of permanent TCP/device key; raw key not stored)
- `d_http_device_key_hash` (BCrypt hash of dedicated HTTP config key)
- `d_tcp_last_seen` (last TCP activity/heartbeat timestamp)

### Provisioning flow (as implemented)

1. **Create device in backend** (Android app or API): owner provides device name, unique ID, SSID/password, etc.
2. **Flash firmware with matching bootstrap key** (`ESP_BOOTSTRAP_KEY` in firmware must match backend `app.esp.bootstrap-key`).
3. **ESP boots and connects to Wi-Fi** (saved/fallback).
4. **ESP calls config endpoint**:
   - If no device key is saved (or key rejected), it uses `X-ESP-Bootstrap-Key`.
   - Backend validates bootstrap key, generates/rotates keys as needed, stores hashes, and returns config JSON including raw keys when issued.
5. **ESP saves config to LittleFS** (SSID/password/device key/status). If Wi-Fi credentials changed, ESP restarts.
6. **ESP connects to TCP server** and authenticates with the permanent device key.

### HTTP config authentication headers (ESP -> backend)

`/api/esp/**` is protected by `EspAuthenticationFilter` + `SecurityConfig`:

| Header | Role / use | Notes |
|---|---|---|
| `X-ESP-Bootstrap-Key` | `ROLE_ESP_BOOTSTRAP` | Used for initial provisioning / key recovery. Validated against configured bootstrap key. |
| `X-ESP-Device-Key` | `ROLE_ESP_DEVICE` | Permanent device key (raw) validated against stored BCrypt hash. Firmware uses this for normal config polling. |
| `X-ESP-HTTP-Device-Key` | `ROLE_ESP_HTTP_DEVICE` | Dedicated HTTP device key (hash stored separately). Supported by backend for normal config polling. |

### Important provisioning notes

- The ESP firmware currently sends the **bootstrap key/device key in plain HTTP headers** when using `http://` API base URL (see firmware comments). Use a trusted network; prefer HTTPS/reverse-proxy hardening for production deployments.
- Raw device keys are only returned by backend when issued/rotated; only hashes are stored.
- If the backend rejects the device key (`401`), firmware marks the key rejected and attempts bootstrap recovery.

## TCP Protocol

The ESP8266 maintains an outbound persistent TCP connection to the backend Netty server for real-time command delivery and status sync.

### Transport / connection

- **Server:** Netty TCP server (`backend/src/main/java/.../tcp/NettyTcpServer.java`)
- **Default port:** `8888` (`app.tcp.port` / `TCP_PORT`)
- **TLS:** optional on backend (`TCP_TLS_ENABLED` + cert/key). ESP default is TLS enabled (`TCP_USE_TLS=1` in `tcp_config.h`) and trusts the configured root CA (ISRG Root X1 by default).
- **Framing:** newline-delimited JSON (`LineBasedFrameDecoder`, max 1024 bytes).
- **ESP reconnect:** exponential backoff (base 2s, max 60s, jitter) on connect/auth failures.

### Message types (verified)

Defined in backend `TcpProtocol`/`TcpMessage` and ESP `tcp_client.h`:

| Type | Direction | Purpose / key fields |
|---|---|---|
| `AUTH` | ESP -> Backend | Authenticate session: `deviceId`, `deviceKey` |
| `AUTH_ACK` | Backend -> ESP | Auth result: `success`, optional `deviceId`, `reason` |
| `RELAY_STATUS` | ESP -> Backend | Report relay state: `deviceId`, `relays` ("0000"-"1111"), `messageId` |
| `RELAY_COMMAND` | Backend -> ESP | Command relay: `commandId`, `relay` (1-4), `state` (`ON`/`OFF`) |
| `COMMAND_ACK` | ESP -> Backend | Command result: `commandId`, `success`, optional `reason` |
| `HEARTBEAT` | ESP -> Backend | Keepalive |
| `HEARTBEAT_ACK` | Backend -> ESP | Keepalive response |
| `SYNC_STATUS` | Backend -> ESP | Authoritative status after auth: `relays` ("0000"-"1111") |
| `ERROR` | Backend -> ESP | Protocol/error notification (e.g. unknown type) |

### Example JSON messages

```json
{"type":"AUTH","deviceId":"123456789012345","deviceKey":"<device-key>"}
```

```json
{"type":"AUTH_ACK","success":true,"deviceId":"123456789012345"}
```

```json
{"type":"SYNC_STATUS","relays":"0100"}
```

```json
{"type":"RELAY_COMMAND","commandId":"<uuid>","relay":2,"state":"ON"}
```

```json
{"type":"COMMAND_ACK","commandId":"<uuid>","success":true}
```

```json
{"type":"RELAY_STATUS","deviceId":"123456789012345","relays":"0100","messageId":"<uuid>"}
```

```json
{"type":"HEARTBEAT"}
```

### Backend TCP behavior (verified)

- Requires `AUTH` first; unauthenticated messages are rejected.
- Validates device key using BCrypt hash stored on the device record.
- Replaces any existing session for the same device ID.
- Updates `d_tcp_last_seen` on heartbeat/auth-related activity.
- Pushes `SYNC_STATUS` after successful auth.
- Waits for command ACKs (default timeout `5000ms`, `app.tcp.command-ack-timeout-ms`).
- Applies basic connection/rate limiting and idle/auth timeouts (`app.tcp.*`).

### ESP TCP behavior (verified)

- Connects only when Wi-Fi is connected and a device key is available.
- Uses `WiFiClientSecure` when `TCP_USE_TLS=1`; validates server cert against configured root CA.
- Sends periodic heartbeats (`TCP_HEARTBEAT_INTERVAL_MS`, default 30s).
- Applies `SYNC_STATUS` immediately to GPIO state.
- Publishes relay status after command application and on dirty/local-state sync conditions.

## OTA Firmware Updates

The firmware supports **two OTA methods** on the same build: **ArduinoOTA** (PlatformIO/espota) and **ElegantOTA** (browser upload). Both are intended for **trusted LAN use only**.

### Common safety behavior (both OTA methods)

- OTA is initialized only when Wi-Fi is connected (`WiFi.status() == WL_CONNECTED`).
- If Wi-Fi is not connected during setup, OTA initialization is deferred and retried in `loop()` after Wi-Fi connects.
- OTA setup does **not** disconnect the TCP client and does **not** reset relays.
- OTA handlers are serviced in `loop()` (`ArduinoOTA.handle()`, `elegantOtaServer.handleClient()`, `ElegantOTA.loop()`).
- During an actual OTA flash, normal network handling may be interrupted briefly (expected). The device reboots after a successful upload and then reconnects Wi-Fi/TCP normally.
- **No OTA password is hardcoded or printed.** Passwords come from compile-time macros.

### ArduinoOTA (PlatformIO / terminal)

**What it is:** ArduinoOTA (ESP8266 Arduino OTA) for LAN uploads from PlatformIO/terminal.

**Configuration:**

- Password macro: `OTA_PASSWORD` (from `secrets.h`, default empty in `tcp_config.h`).
- If `OTA_PASSWORD` is empty, ArduinoOTA is **disabled** and a warning is logged.
- Hostname: `HomeAutomationESP-<deviceId>` (device ID is MAC-derived at runtime).
- Port: default espota port (`8266`, configured in `platformio.ini` OTA env).
- Upload protocol: `espota` (PlatformIO env `nodemcuv2-ota`).

**Build/upload commands:**

```bash
cd HomeAutomationESPFile

# Initial USB flash
pio run -e nodemcuv2 -t upload

# Subsequent LAN OTA upload (PlatformIO espota)
pio run -e nodemcuv2-ota -t upload
```

> The `nodemcuv2-ota` env is configured for `espota` with `upload_port = ${sysenv.ESP32_IP}`. In this workspace, `platformio.ini` also contains a hardcoded `upload_flags = --auth=...` value (pre-existing). **Do not commit real OTA passwords**; prefer resolving auth from a local secret store (for example macOS Keychain) or local environment variables before sharing/committing.

**PlatformIO OTA env (current):**

- `upload_protocol = espota`
- `upload_port = ${sysenv.ESP32_IP}` (or Keychain-resolved IP in shell command)
- `upload_flags = --auth=...` resolved from Keychain (`OTA_PASS`)
- `upload_timeout = 60`

**Find device IP / mDNS name:**

- Check serial logs for Wi-Fi IP / OTA ready message.
- Check your router/DHCP leases.
- mDNS lookup (LAN): `dns-sd -G v4 HomeAutomationESP-<deviceId>.local`

Example:

```bash
dns-sd -G v4 HomeAutomationESP-123456789012345.local
```

### ElegantOTA (browser)

**What it is:** ElegantOTA v4 browser upload UI served by the ESP8266.

**Configuration:**

- Password macro: `ELEGANTOTA_PASSWORD` (from `secrets.h`; fallback to `OTA_PASSWORD` if not defined).
- If `ELEGANTOTA_PASSWORD` is empty, ElegantOTA is **disabled** and a warning is logged.
- URL: `http://<device-ip>/update`
- Server: synchronous `ESP8266WebServer` on port `80`
- Auth: HTTP Basic Auth (`ElegantOTA.begin(&elegantOtaServer, "", ELEGANTOTA_PASSWORD)`) — username is empty, password is `ELEGANTOTA_PASSWORD`
- Async mode is disabled by default (`ELEGANTOTA_USE_ASYNC_WEBSERVER=0` build flag) to avoid adding an async TCP stack alongside the persistent device TCP client.

**Usage:**

1. Ensure the ESP is connected to Wi-Fi and on the same LAN as your computer.
2. Open `http://<device-ip>/update` in a browser.
3. Enter the ElegantOTA password when prompted (HTTP Basic Auth).
4. Upload the firmware binary built by PlatformIO (e.g. `.pio/build/nodemcuv2/firmware.bin`).
5. Wait for upload completion; device reboots automatically on successful update.

**Security notes (ElegantOTA):**

- LAN-only. Do not port-forward or expose port 80 publicly.
- Uses password auth, but transport is plain HTTP on LAN (no TLS on this portal).
- No OTA credentials are logged by the firmware.

### Verification checklist (real hardware)

- [ ] ArduinoOTA upload succeeds from Mac/PlatformIO on same LAN
- [ ] ElegantOTA page loads at `http://<device-ip>/update`
- [ ] ElegantOTA rejects wrong/missing password
- [ ] ElegantOTA accepts correct password and completes upload
- [ ] Device reboots after successful OTA
- [ ] Device reconnects to Wi-Fi and backend TCP after reboot
- [ ] Relay control still works after OTA
- [ ] Config polling still works after OTA

> Build/static verification was performed for the OTA implementation in this repo state; hardware OTA validation still requires the checklist above on a real device/network.

## API Documentation

Base URL depends on environment (examples):

- Local (backend `local` profile): `http://localhost:18080`
- Production: configured behind your deployed backend domain/proxy

All `/api/devices/**` endpoints require JWT auth (`Authorization: Bearer <token>`).
`/api/esp/**` requires ESP device/bootstrap headers (not JWT).

### REST endpoints (verified)

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/auth/register` | Public | Register a user |
| POST | `/api/auth/login` | Public | Login, returns JWT |
| POST | `/api/auth/logout` | JWT | Invalidate current JWT (bumps token version) |
| DELETE | `/api/auth/account` | JWT + password | Permanently delete the authenticated user's account and all associated data |
| POST | `/api/devices/add` | JWT | Create a device |
| GET | `/api/devices/list` | JWT | List devices owned by user (includes computed `online`) |
| GET | `/api/devices/{id}` | JWT | Get device detail |
| PUT | `/api/devices/{id}` | JWT | Update device |
| DELETE | `/api/devices/{id}` | JWT | Delete device |
| POST | `/api/devices/{id}/relays` | JWT | Send relay command (`relay` 1-4, `state` ON/OFF) |
| PATCH | `/api/devices/{id}/status` | JWT | Manually update stored 4-bit status |
| GET | `/api/esp/config/{deviceId}` | ESP key/bootstrap | ESP config polling / provisioning |

### Account deletion (`DELETE /api/auth/account`)

- Authenticated with `Authorization: Bearer <JWT>`; the user ID comes only from the JWT security context.
- Requires JSON body `{"password":"<current password>"}`; verified with BCrypt against the user's stored password hash.
- Deletes in a single transaction (FK-safe order): scheduler execution history, scheduler-device links, schedulers (disabled first so concurrent runs are skipped), password reset tokens, the user's owned devices, and the user row.
- After commit, active Netty TCP sessions for the user's devices are closed and evicted; the deleted user's JWTs no longer authenticate and reset links are invalidated.
- Android entry point: drawer **Delete Account** (warning → current-password reauthentication → confirmation dialog). Local session and pin/sort preferences are cleared **only** after confirmed server success, then navigates to Login.
- Public webpage entry point: [`web/delete-account.php`](web/delete-account.php) → upload as `delete-account.php` on `https://privacypolicies.freeutils.store`. It calls `POST /api/auth/login` (with the registered phone number **or** email in the `phone` field) and then `DELETE /api/auth/account` with the JWT and current password. Credentials and JWT stay in browser memory only, and success is shown only after backend confirmation.
- CORS is restricted to the exact origin `https://privacypolicies.freeutils.store` on `/api/auth/login` and `/api/auth/account` only (`config/CorsConfig.java`); no wildcard origins and no credentialed CORS. `AuthRateLimiter` applies best-effort per-IP/per-identifier login limits and per-IP/per-user deletion limits (returns HTTP 429). For multi-instance deployments, enforce equivalent limits at the reverse proxy/edge.
- Data handling and deletion details are documented in [`docs/PRIVACY_POLICY.md`](docs/PRIVACY_POLICY.md).

### Request/response shapes (summary)

#### Register (`POST /api/auth/register`)

```json
{
  "name": "User Name",
  "phone": "9999999999",
  "email": "user@example.com",
  "password": "strong-password"
}
```

Response: API envelope with `success`, `message`, `data` (`null` on success).

#### Login (`POST /api/auth/login`)

The `phone` field accepts either the registered phone number or the registered email address (Android sends the phone number; the deletion webpage accepts either):

```json
{
  "phone": "user@example.com",
  "password": "strong-password"
}
```

Response `data` includes token and user fields (see `AuthResponse`).

#### Add/update device

```json
{
  "name": "Living Room Board",
  "uniqueId": "123456789012345",
  "ssid": "HomeWiFi",
  "wifiPassword": "wifi-password",
  "status": "0000"
}
```

Notes:
- `uniqueId` max length 50.
- `status` must match `^[01]{4}$`.
- Update (`PUT`) currently requires the same fields (including `wifiPassword` and `status`) per DTO validation.

#### Relay command (`POST /api/devices/{id}/relays`)

```json
{
  "relay": 1,
  "state": "ON"
}
```

Response `data` (example fields): `sent`, `acknowledged`, `status` (current stored status), optional `reason`.

Possible outcomes include:
- command acknowledged
- device offline / command not sent (status may still be persisted)
- command sent but acknowledgement timed out

#### ESP config (`GET /api/esp/config/{deviceId}`)

Headers (one of):
- `X-ESP-Device-Key: <key>` (normal polling)
- `X-ESP-Bootstrap-Key: <bootstrap-key>` (provisioning/recovery)

Response `data` (ESP-facing DTO): `deviceId`, `ssid`, `password`, `d_status`, and optionally `deviceKey` when issued/rotated.

## Database

### MySQL (runtime)

Configured via Spring datasource properties (`application.properties`) using environment variables.

- Default local DB name: `home_automation` (from `.env.example` / local profile)
- JPA: `spring.jpa.hibernate.ddl-auto=update` (schema auto-updated by Hibernate)
- SQL init scripts: `spring.sql.init.mode=never`

### Tables / entities (verified)

#### `hae_users` (entity: `User`)

- `u_id` (PK, auto increment)
- `u_name`
- `u_phone` (unique)
- `u_mail` (unique)
- `u_pass` (BCrypt hash)
- `u_devices` (TEXT; legacy/list field present in entity)

#### `hae_devices` (entity: `Device`)

- `d_id` (PK, auto increment)
- `d_name`
- `d_unique_id` (unique)
- `d_ssid`
- `d_pass` (Wi-Fi password for device config; stored as configured by current implementation)
- `d_owner` (user ID)
- `d_status` (4-char relay bit string, e.g. `0000`)
- `d_device_key_hash` (BCrypt hash, nullable until provisioned)
- `d_http_device_key_hash` (BCrypt hash, nullable until issued)
- `d_tcp_last_seen` (timestamp, nullable)

### Migration / cleanup SQL

`backend/src/main/resources/db/cleanup/V1__remove_legacy_ota_tables.sql` is a **manual** cleanup script (not auto-applied). It drops legacy OTA tables (`ota_update_jobs`, `firmware_releases`) if present. It intentionally does **not** touch users/devices/auth/wifi/status data.

## Security

### Secrets handling

- **Do not commit secrets.** `.env`, `HomeAutomationESPFile/include/secrets.h`, and `HomeAutomationESPFile/include/tcp_config.h` are gitignored.
- Use templates/examples:
  - `.env.example`
  - `HomeAutomationESPFile/include/secrets.example.h`
- Rotate any credential that was accidentally exposed.

### Backend security model

- **User auth:** JWT (`Authorization: Bearer ...`), stateless Spring Security.
- **Passwords:** BCrypt-hashed (`PasswordEncoder` bean).
- **ESP auth:** header-based (`X-ESP-*`) for `/api/esp/**` only; no user JWT on ESP endpoints.
- **Device keys:** raw keys are not stored; BCrypt hashes are stored (`d_device_key_hash`, `d_http_device_key_hash`).
- **CORS:** `/api/**` currently allows `*` origins and common methods/headers (review before production hardening).

### Firmware / transport notes

- **TCP device channel:** supports TLS (`TCP_USE_TLS=1` default). Backend TLS is configurable and off by default in properties; enable with cert/key for real deployments.
- **ESP HTTP config polling:** uses plain HTTP by default (`API_BASE_URL` is `http://...` in firmware). Bootstrap/device keys are sent as headers in that request path; protect the network and consider HTTPS/reverse-proxy hardening.
- **OTA:** password-protected (ArduinoOTA password / ElegantOTA Basic Auth). Empty passwords disable OTA features.
- **No credential logging:** firmware and backend avoid printing raw keys/passwords in normal paths (still review logs before sharing).

### Sensitive items to keep out of Git

- `.env`
- `HomeAutomationESPFile/include/secrets.h`
- certificates/private keys (`*.pem`, `*.key`, `*.crt`, keystores)
- local IDE/OS files (`.DS_Store`, etc.)

## Deployment

### Backend (GitHub Actions + SSH/systemd)

Workflow: `.github/workflows/deploy-backend.yml`

- Trigger: push to `main` or manual `workflow_dispatch`
- Builds backend JAR on Ubuntu (`./gradlew clean bootJar`)
- Copies JAR to droplet via SCP
- SSHes into droplet, replaces `/opt/homeautomation/homeautomation.jar`, restarts `homeautomation.service`
- Performs HTTPS health check: `https://homeautomationesp.freeutils.store/actuator/health`

**Required GitHub Actions secrets** (as used by workflow): `DROPLET_SSH_KEY`, `DROPLET_HOST`, `DROPLET_USER` (plus server-side service/env configuration).

### Production runtime notes (important)

- `application-prod.properties` expects env vars (no secret defaults) including DB/JWT/bootstrap and TCP settings.
- Prod profile sets `server.port=18080` and enables TCP TLS (`app.tcp.tls-enabled=true`) with cert/key paths.
- Ensure the production environment file (e.g. `/etc/homeautomation.env`, referenced by docs/scripts) matches the properties expected by the app.

### Android deployment

- Build debug/release via Gradle/Android Studio.
- Set `BuildConfig.BASE_URL` to the correct backend URL for the target environment.
- Release signing/distribution config is not documented in this repo beyond the Gradle setup; configure standard Android signing before publishing.

### ESP deployment

- Flash initial firmware over USB.
- For LAN OTA updates after initial flash:
  - ArduinoOTA via PlatformIO `nodemcuv2-ota`
  - ElegantOTA via browser at `http://<device-ip>/update`
- Keep OTA on trusted LAN only.

## Troubleshooting

### ESP cannot connect to Wi-Fi

- Verify `FALLBACK_WIFI_SSID/PASSWORD` and/or saved device Wi-Fi credentials.
- Confirm 2.4 GHz Wi-Fi availability (ESP8266 does not support 5 GHz).
- Check serial logs (`pio device monitor -b 115200`) for scan results and Wi-Fi status.
- Ensure SSID/password are exact (case-sensitive SSID).

### ESP config fetch fails

- Verify `API_BASE_URL` / `API_HTTP_PORT` point to the reachable backend.
- Confirm backend is running and `GET /api/esp/config/{deviceId}` is reachable.
- Check bootstrap key match (`ESP_BOOTSTRAP_KEY` firmware vs backend).
- If device key was rejected, firmware will attempt bootstrap recovery; verify bootstrap key and device registration.
- `404` means device is not registered for that `deviceId`.

### ESP config works but TCP stays offline

- Verify backend TCP server is enabled (`TCP_ENABLED=true`) and listening on `TCP_PORT` (default 8888).
- Verify firewall/security group allows the TCP port.
- Check TLS mismatch:
  - ESP `TCP_USE_TLS=1` requires backend TLS enabled with compatible cert/key.
  - For local plaintext testing, both sides must be configured consistently (ESP compile-time `TCP_USE_TLS`, backend `TCP_TLS_ENABLED`).
- Check device key provisioning state (`d_device_key_hash` must exist; bootstrap must have succeeded).

### Android cannot reach backend

- Confirm `BuildConfig.BASE_URL` is correct for emulator/device network.
- Emulator uses `10.0.2.2` to reach host machine (not `localhost`).
- Physical device must reach backend over LAN/public URL; use correct scheme/port.
- Backend CORS is permissive for `/api/**`, but network/DNS/firewall issues are more common.

### Relay toggles but hardware does not switch

- Confirm GPIO wiring matches `RELAY_PINS` in `main.cpp`.
- Confirm relay module logic (active-low vs active-high).
- Verify power supply capacity for relay coils.
- Check serial logs for applied relay status.

### OTA issues

- **ArduinoOTA not visible / not ready:** ensure Wi-Fi connected and `OTA_PASSWORD` is non-empty; check serial log for OTA hostname.
- **ArduinoOTA auth fails:** verify Keychain/PlatformIO auth matches `OTA_PASSWORD` compiled into firmware.
- **ElegantOTA page not loading:** confirm device IP, same LAN, port 80 reachable; ensure `ELEGANTOTA_PASSWORD` is non-empty.
- **ElegantOTA auth fails:** use correct password (empty username).
- **OTA upload interrupts device control temporarily:** expected during flash write; device should reboot and recover.

## Future Improvements

- Add HTTPS for ESP config polling (or move provisioning to a more secure channel) to protect headers on untrusted networks.
- Add automated DB migrations (Flyway/Liquibase) instead of relying only on Hibernate `ddl-auto=update`.
- Add backend integration tests for TCP/REST command flows in CI (workflow currently deploys on push to `main`).
- Add Android build/test CI workflow.
- Add OTA firmware version reporting / rollback strategy (currently no firmware version endpoint or OTA job tracking in backend).
- Improve production hardening docs (reverse proxy/TLS termination, firewall rules, secrets management).
- Consider exposing a read-only device diagnostics endpoint/UI for Wi-Fi/RSSI/firmware version (requires careful auth design).

## License

No `LICENSE` file was found in this repository at the time of writing. Add a license file (and update this section) before public distribution if you intend to grant reuse rights.

---
