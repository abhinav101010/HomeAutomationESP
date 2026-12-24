/*
 * ESP8266 NodeMCU firmware for HomeAutomation.
 *
 * Boards Manager: "esp8266" by ESP8266 Community (tested targeting NodeMCU 1.0
 * / ESP-12E). Libraries: ArduinoJson (6.x), ESP8266WiFi, ESP8266HTTPClient,
 *            WiFiClient, LittleFS (core).
 *
 * Normal device config sync uses plain HTTP to the configured backend.
 */

#include <ArduinoJson.h>
#include <ArduinoOTA.h>
#include <ESP8266HTTPClient.h>
#include <ESP8266WebServer.h>
#include <ESP8266WiFi.h>
#include <ElegantOTA.h>
#include <LittleFS.h>
#include <WiFiClient.h>
#include <string.h>
#include <time.h>

#include "secrets.h"
#include "tcp_client.h"

// Browser-based OTA (ElegantOTA) password. Override in secrets.h; empty
// disables ElegantOTA rather than exposing an unauthenticated update portal.
#ifndef ELEGANTOTA_PASSWORD
#define ELEGANTOTA_PASSWORD OTA_PASSWORD
#endif

// -----------------------------------------------------------------------------
// Central configuration (all user-changeable settings live here)
// -----------------------------------------------------------------------------
static const uint8_t FIRMWARE_VERSION = 1;

// Device ID generation: prefix + factory MAC (no colons, uppercase).
static const char *DEVICE_ID_PREFIX = "";

// Backend base URL and config path.
// API_HTTP_PORT: 0 = use scheme default (80 for http). Set to 8080 when the ESP
// must reach the Spring Boot backend directly (no reverse proxy on port 80).
// The legacy .ino appended :8080; production domain may be reverse-proxied on
// 80 -> 8080.
static const char *API_BASE_URL = "http://homeautomationesp.freeutils.store";
static const uint16_t API_HTTP_PORT = 0;
static const char *API_CONFIG_PATH_PREFIX = "/api/esp/config/";

// Bootstrap credential and fallback Wi-Fi credentials are in secrets.h
// (gitignored). Bootstrap key must match backend property app.esp.bootstrap-key
// (ESP_BOOTSTRAP_KEY environment variable).

// Four relay GPIOs (NodeMCU labels). Active-low relay modules: ON=LOW,
// OFF=HIGH.
static const uint8_t RELAY_PINS[4] = {D1, D5, D6, D7};
static const uint8_t RELAY_ON_LEVEL = HIGH;
static const uint8_t RELAY_OFF_LEVEL = LOW;

// Timing (milliseconds).
static const unsigned long WIFI_CONNECT_TIMEOUT_MS = 20000;
static const unsigned long WIFI_RETRY_DELAY_MS = 5000;
static const unsigned long HTTP_REQUEST_TIMEOUT_MS = 10000;
static const unsigned long POLL_INTERVAL_MS = 10000;

// Storage.
static const char *CONFIG_FILE = "/esp_config.json";
static const char *CONFIG_TEMP_FILE = "/esp_config.json.tmp";
static const char *CONFIG_BACKUP_FILE = "/esp_config.json.bak";
static const size_t MAX_CONFIG_SIZE = 2048;

// -----------------------------------------------------------------------------
// Runtime state
// -----------------------------------------------------------------------------

enum ConfigFetchResult {
  CONFIG_FETCH_OK = 0,
  CONFIG_FETCH_NETWORK_ERROR = 1,
  CONFIG_FETCH_INVALID_PAYLOAD = 2,
  CONFIG_FETCH_KEY_REJECTED = 3,
  CONFIG_FETCH_DEVICE_UNKNOWN = 4
};

enum WifiTarget { WIFI_TARGET_SAVED = 0, WIFI_TARGET_FALLBACK = 1 };

/** Ensures HTTPClient::end() runs on every path after a successful begin(). */
struct HttpClientGuard {
  explicit HttpClientGuard(HTTPClient &client) : http(client) {}
  ~HttpClientGuard() { http.end(); }
  HTTPClient &http;
};

static String deviceId;
static String savedSsid;
static String savedPassword;
static String savedDeviceKey;
static String lastStatus = "0000";
static String lastPersistedStatus = "0000";
static bool fsMounted = false;
static bool configFetchPending = true;
static bool statusSavePending = false;
static unsigned long statusSaveDueMs = 0;
static const unsigned long STATUS_SAVE_DEBOUNCE_MS = 400;
static const unsigned long STATUS_SAVE_RETRY_MS = 2000;
static unsigned long lastPollMs = 0;
static unsigned long lastWifiAttemptMs = 0;
static WifiTarget wifiNextTarget = WIFI_TARGET_SAVED;
static uint8_t wifiAttemptsInCycle = 0;
static unsigned long wifiConsecutiveFailedCycles = 0;
static uint8_t activeWifiTarget = WIFI_TARGET_SAVED;
static bool deviceKeyRejected = false;

static EspTcpClient tcpClient;
static bool tcpClientBegun = false;
static String lastPublishedStatus = "";
static bool otaInitialized = false;
static ESP8266WebServer elegantOtaServer(80);
static bool elegantOtaInitialized = false;
static bool webServerStarted = false;
static unsigned int elegantOtaLastDecile = 0;

// -----------------------------------------------------------------------------
// Helpers
// -----------------------------------------------------------------------------

static String generateDeviceId() {
  uint8_t mac[6];
  WiFi.macAddress(mac);

  // Full 48-bit MAC as decimal. Max value is 2^48-1 = 281474976710655 (15
  // digits). Split into high/low 32-bit-safe chunks since String can't format a
  // 64-bit value directly.
  uint64_t macNum = 0;
  for (int i = 0; i < 6; i++) {
    macNum = (macNum << 8) | mac[i];
  }

  // Pad with leading zeros so the ID is always a fixed 15 digits (avoids
  // ambiguity and keeps string-based uniqueId comparisons in the backend
  // simple).
  char buf[16];
  snprintf(buf, sizeof(buf), "%015llu", (unsigned long long)macNum);

  String id = DEVICE_ID_PREFIX;
  id += buf;
  return id;
}

static bool isValidStatus(const String &status) {
  if (status.length() != 4)
    return false;
  for (int i = 0; i < 4; i++) {
    char c = status.charAt(i);
    if (c != '0' && c != '1')
      return false;
  }
  return true;
}

static bool saveConfig(const String &ssid, const String &password,
                       const String &deviceKey, const String &status);

static void applyDeviceStatus(const String &status) {
  if (!isValidStatus(status)) {
    Serial.println(
        F("[WARN] Invalid status received; keeping last relay state"));
    return;
  }
  lastStatus = status;
  for (int i = 0; i < 4; i++) {
    uint8_t level =
        (status.charAt(i) == '1') ? RELAY_ON_LEVEL : RELAY_OFF_LEVEL;
    digitalWrite(RELAY_PINS[i], level);
  }
  Serial.print(F("[INFO] Relay states applied: "));
  Serial.println(lastStatus);
}

static void scheduleRelayStatusSave(const char *reason) {
  if (!isValidStatus(lastStatus)) return;
  // Do not write when the state hasn't changed from the last persisted value.
  if (!statusSavePending && lastPersistedStatus == lastStatus) return;
  statusSaveDueMs = millis() + STATUS_SAVE_DEBOUNCE_MS;
  if (!statusSavePending) {
    Serial.print(F("[INFO] Relay status save scheduled ("));
    Serial.print(reason);
    Serial.println(F(")"));
  }
  statusSavePending = true;
}

static void persistRelayStatusIfDue() {
  if (!statusSavePending) return;
  if (!isValidStatus(lastStatus)) {
    statusSavePending = false;
    return;
  }
  if (lastPersistedStatus == lastStatus) {
    statusSavePending = false;
    return;
  }
  unsigned long now = millis();
  if ((long)(now - statusSaveDueMs) < 0) return;

  // Persist only the latest relay status. Credentials/device keys are kept
  // unchanged; saveConfig() preserves the existing atomic temp/backup/rename flow.
  if (savedSsid.length() == 0 || savedPassword.length() == 0 ||
      savedDeviceKey.length() == 0) {
    Serial.println(F("[WARN] Relay status save deferred: config credentials/key not available"));
    statusSaveDueMs = now + STATUS_SAVE_RETRY_MS;
    statusSavePending = true;
    return;
  }
  if (!fsMounted) {
    Serial.println(F("[WARN] Relay status save deferred: LittleFS not mounted"));
    statusSaveDueMs = now + STATUS_SAVE_RETRY_MS;
    statusSavePending = true;
    return;
  }

  Serial.print(F("[INFO] Persisting relay status: "));
  Serial.println(lastStatus);
  bool ok = saveConfig(savedSsid, savedPassword, savedDeviceKey, lastStatus);
  if (ok) {
    lastPersistedStatus = lastStatus;
    statusSavePending = (lastPersistedStatus != lastStatus);
    if (statusSavePending) {
      // Status changed while writing; debounce again.
      statusSaveDueMs = millis() + STATUS_SAVE_DEBOUNCE_MS;
    }
    Serial.println(F("[INFO] Relay status persisted"));
  } else {
    Serial.println(F("[ERROR] Relay status persist failed; will retry"));
    statusSaveDueMs = millis() + STATUS_SAVE_RETRY_MS;
    statusSavePending = true; // retain pending save for later retry
  }
}

static const char *wifiStatusName(wl_status_t status) {
  switch (status) {
  case WL_IDLE_STATUS:
    return "WL_IDLE_STATUS";
  case WL_NO_SSID_AVAIL:
    return "WL_NO_SSID_AVAIL";
  case WL_SCAN_COMPLETED:
    return "WL_SCAN_COMPLETED";
  case WL_CONNECTED:
    return "WL_CONNECTED";
  case WL_CONNECT_FAILED:
    return "WL_CONNECT_FAILED";
  case WL_CONNECTION_LOST:
    return "WL_CONNECTION_LOST";
  case WL_DISCONNECTED:
    return "WL_DISCONNECTED";
  case WL_NO_SHIELD:
    return "WL_NO_SHIELD";
  default:
    return "WL_UNKNOWN";
  }
}

static const char *encryptionTypeName(uint8_t type) {
  switch (type) {
  case ENC_TYPE_NONE:
    return "OPEN";
  case ENC_TYPE_WEP:
    return "WEP";
  case ENC_TYPE_TKIP:
    return "WPA/PSK (TKIP)";
  case ENC_TYPE_CCMP:
    return "WPA2/PSK (CCMP)";
  case ENC_TYPE_AUTO:
    return "WPA/WPA2/PSK (AUTO)";
  default:
    return "UNKNOWN";
  }
}

static void logHeapCheckpoint(const char *tag, const char *stage) {
  Serial.print(F("[DIAG]["));
  Serial.print(tag);
  Serial.print(F("] heap "));
  Serial.print(stage);
  Serial.print(F(" free="));
  Serial.print(ESP.getFreeHeap());
  Serial.print(F(" frag="));
  Serial.print(ESP.getHeapFragmentation());
  Serial.print(F(" maxBlock="));
  Serial.println(ESP.getMaxFreeBlockSize());
}

static void logStackWatermark(const char *tag, const char *stage) {
  // cont_get_free_stack is available on ESP8266 Arduino core.
  extern uint32_t cont_get_free_stack(void);
  Serial.print(F("[DIAG]["));
  Serial.print(tag);
  Serial.print(F("] stack "));
  Serial.print(stage);
  Serial.print(F(" contFree="));
  Serial.println(cont_get_free_stack());
}

static void logNetworkDiagnostics(const char *tag) {
  Serial.print(F("[DIAG]["));
  Serial.print(tag);
  Serial.print(F("] wifi="));
  Serial.print(wifiStatusName(WiFi.status()));
  Serial.print(F(" ip="));
  Serial.print(WiFi.localIP().toString());
  Serial.print(F(" rssi="));
  Serial.println(WiFi.RSSI());
}

static void printWifiFailureDiagnostics() {
  wl_status_t status = WiFi.status();
  Serial.print(F("[WARN] Wi-Fi status: "));
  Serial.print(static_cast<int>(status));
  Serial.print(F(" ("));
  Serial.print(wifiStatusName(status));
  Serial.println(')');
}

static void initRelayPins() {
  // Write the OFF level before switching to OUTPUT to minimize startup
  // activation.
  for (int i = 0; i < 4; i++) {
    digitalWrite(RELAY_PINS[i], RELAY_OFF_LEVEL);
    pinMode(RELAY_PINS[i], OUTPUT);
  }
  Serial.println(F("[INFO] Relays initialized OFF"));
}

static bool initLittleFs() {
  // Never format automatically: existing configuration must not be destroyed.
  if (LittleFS.begin()) {
    fsMounted = true;
    return true;
  }
  fsMounted = false;
  Serial.println(
      F("[ERROR] LittleFS mount failed; existing config was not modified"));
  return false;
}

static bool readFileToString(const char *path, String &out) {
  out = "";
  if (!fsMounted)
    return false;

  File file = LittleFS.open(path, "r");
  if (!file || file.isDirectory()) {
    Serial.print(F("[WARN] Could not read file: "));
    Serial.println(path);
    return false;
  }

  size_t size = file.size();
  if (size == 0 || size > MAX_CONFIG_SIZE) {
    file.close();
    Serial.println(F("[WARN] Config file size is invalid"));
    return false;
  }

  out.reserve(size + 1);
  size_t bytesRead = 0;
  while (bytesRead < size && file.available() > 0) {
    int value = file.read();
    if (value < 0)
      break;
    out += static_cast<char>(value);
    bytesRead++;
  }
  file.close();

  if (bytesRead != size) {
    Serial.println(F("[WARN] Config file read was incomplete"));
    return false;
  }
  return true;
}

/** Parses and validates saved/written config JSON. Never logs field values. */
static bool parseConfigJson(const String &json, String *ssidOut,
                            String *passwordOut, String *keyOut,
                            String *statusOut) {
  StaticJsonDocument<1024> doc;
  DeserializationError err = deserializeJson(doc, json);
  if (err) {
    Serial.print(F("[WARN] Config JSON parse failed: "));
    Serial.println(err.c_str());
    return false;
  }

  const char *s = doc["ssid"];
  const char *p = doc["password"];
  const char *k = doc["deviceKey"];
  const char *st = doc["d_status"];

  if (s == nullptr || strlen(s) == 0) {
    Serial.println(F("[WARN] Config JSON missing SSID"));
    return false;
  }
  if (p == nullptr || strlen(p) == 0) {
    Serial.println(F("[WARN] Config JSON missing password"));
    return false;
  }
  if (k == nullptr || strlen(k) == 0) {
    Serial.println(F("[WARN] Config JSON missing device key"));
    return false;
  }

  String parsedStatus(
      "0000"); // backward compatibility with configs saved without d_status
  if (st != nullptr) {
    String candidate(st);
    if (!isValidStatus(candidate)) {
      Serial.println(F("[WARN] Config JSON has invalid d_status"));
      return false;
    }
    parsedStatus = candidate;
  }

  if (ssidOut != nullptr)
    *ssidOut = String(s);
  if (passwordOut != nullptr)
    *passwordOut = String(p);
  if (keyOut != nullptr)
    *keyOut = String(k);
  if (statusOut != nullptr)
    *statusOut = parsedStatus;
  return true;
}

static bool loadConfig(String &ssid, String &password, String &deviceKey,
                       String &status) {
  ssid = "";
  password = "";
  deviceKey = "";
  status = "0000";

  if (!fsMounted)
    return false;
  if (!LittleFS.exists(CONFIG_FILE)) {
    Serial.println(F("[INFO] No saved ESP config"));
    return false;
  }

  String json;
  if (!readFileToString(CONFIG_FILE, json)) {
    Serial.println(F("[WARN] Saved config could not be read"));
    return false;
  }

  if (!parseConfigJson(json, &ssid, &password, &deviceKey, &status)) {
    Serial.println(F("[WARN] Saved config rejected; using fallback Wi-Fi"));
    ssid = "";
    password = "";
    deviceKey = "";
    status = "0000";
    return false;
  }
  return true;
}

static bool writeConfigFile(const char *path, const String &json) {
  if (!fsMounted || json.length() == 0)
    return false;

  File file = LittleFS.open(path, "w");
  if (!file) {
    Serial.print(F("[ERROR] Could not open for write: "));
    Serial.println(path);
    return false;
  }

  size_t written = file.write(reinterpret_cast<const uint8_t *>(json.c_str()),
                              json.length());
  file.flush();
  file.close();
  if (written != json.length()) {
    Serial.println(F("[ERROR] Config write was incomplete"));
    LittleFS.remove(path);
    return false;
  }

  // Validate what was actually written before accepting it.
  String verify;
  String checkSsid, checkPassword, checkKey, checkStatus;
  if (!readFileToString(path, verify) ||
      !parseConfigJson(verify, &checkSsid, &checkPassword, &checkKey,
                       &checkStatus)) {
    Serial.println(F("[ERROR] Written config failed validation"));
    LittleFS.remove(path);
    return false;
  }
  return true;
}

static bool restoreBackup() {
  if (!fsMounted || !LittleFS.exists(CONFIG_BACKUP_FILE))
    return false;
  if (LittleFS.rename(CONFIG_BACKUP_FILE, CONFIG_FILE)) {
    Serial.println(F("[INFO] Previous config restored"));
    return true;
  }
  Serial.println(F("[ERROR] Could not restore previous config"));
  return false;
}

static bool saveConfig(const String &ssid, const String &password,
                       const String &deviceKey, const String &status) {
  // Never persist empty credentials/keys or an invalid status over valid
  // values.
  if (ssid.length() == 0 || password.length() == 0 || deviceKey == nullptr ||
      deviceKey.length() == 0 || !isValidStatus(status)) {
    Serial.println(F("[WARN] Refusing to save empty or invalid config values"));
    return false;
  }
  if (!fsMounted) {
    Serial.println(F("[WARN] LittleFS not mounted; config not saved"));
    return false;
  }

  StaticJsonDocument<1024> doc;
  doc["ssid"] = ssid;
  doc["password"] = password;
  doc["deviceKey"] = deviceKey;
  doc["d_status"] = status;

  String json;
  serializeJson(doc, json);
  if (json.length() == 0) {
    Serial.println(F("[ERROR] Config serialization failed"));
    return false;
  }

  // Write and validate a temporary file first. Existing config stays intact
  // until success.
  if (!writeConfigFile(CONFIG_TEMP_FILE, json)) {
    Serial.println(
        F("[ERROR] Temporary config write failed; existing config kept"));
    LittleFS.remove(CONFIG_TEMP_FILE);
    return false;
  }

  if (LittleFS.exists(CONFIG_BACKUP_FILE) &&
      !LittleFS.remove(CONFIG_BACKUP_FILE)) {
    Serial.println(
        F("[WARN] Could not clear stale config backup; existing config kept"));
    LittleFS.remove(CONFIG_TEMP_FILE);
    return false;
  }

  bool hadConfig = LittleFS.exists(CONFIG_FILE);
  if (hadConfig && !LittleFS.rename(CONFIG_FILE, CONFIG_BACKUP_FILE)) {
    Serial.println(
        F("[ERROR] Could not back up existing config; existing config kept"));
    LittleFS.remove(CONFIG_TEMP_FILE);
    return false;
  }

  if (!LittleFS.rename(CONFIG_TEMP_FILE, CONFIG_FILE)) {
    Serial.println(
        F("[ERROR] Could not replace config; restoring previous file"));
    restoreBackup();
    LittleFS.remove(CONFIG_TEMP_FILE);
    return false;
  }

  // Final validation after replacement.
  String verify;
  String checkSsid, checkPassword, checkKey, checkStatus;
  if (!readFileToString(CONFIG_FILE, verify) ||
      !parseConfigJson(verify, &checkSsid, &checkPassword, &checkKey,
                       &checkStatus)) {
    Serial.println(F(
        "[ERROR] Replaced config failed validation; restoring previous file"));
    LittleFS.remove(CONFIG_FILE);
    restoreBackup();
    return false;
  }

  if (LittleFS.exists(CONFIG_BACKUP_FILE) &&
      !LittleFS.remove(CONFIG_BACKUP_FILE)) {
    Serial.println(
        F("[WARN] Could not remove config backup; keeping it for safety"));
  }

  Serial.println(F("[INFO] Saved ESP config"));
  return true;
}

static bool wifiTargetConfigured(WifiTarget target) {
  if (target == WIFI_TARGET_SAVED)
    return savedSsid.length() > 0 && savedPassword.length() > 0;
  return FALLBACK_WIFI_SSID[0] != '\0' && FALLBACK_WIFI_PASSWORD[0] != '\0';
}

static int wifiConfiguredTargetCount() {
  int count = 0;
  if (wifiTargetConfigured(WIFI_TARGET_SAVED)) count++;
  if (wifiTargetConfigured(WIFI_TARGET_FALLBACK)) count++;
  return count;
}

static const char *wifiTargetName(WifiTarget target) {
  return (target == WIFI_TARGET_SAVED) ? "saved" : "fallback";
}

static const char *wifiTargetSsid(WifiTarget target) {
  return (target == WIFI_TARGET_SAVED) ? savedSsid.c_str() : FALLBACK_WIFI_SSID;
}

static const char *wifiTargetPassword(WifiTarget target) {
  return (target == WIFI_TARGET_SAVED) ? savedPassword.c_str()
                                      : FALLBACK_WIFI_PASSWORD;
}

/**
 * Consumes the next target in the fixed saved -> fallback -> saved... cycle
 * and advances the cycle. Unconfigured targets are skipped; if only one
 * target is configured it keeps returning that one. Returns false when
 * neither target is configured.
 */
static bool takeNextWifiTarget(WifiTarget *target) {
  const bool savedOk = wifiTargetConfigured(WIFI_TARGET_SAVED);
  const bool fallbackOk = wifiTargetConfigured(WIFI_TARGET_FALLBACK);

  if (savedOk && fallbackOk) {
    *target = wifiNextTarget;
    wifiNextTarget = (wifiNextTarget == WIFI_TARGET_SAVED) ? WIFI_TARGET_FALLBACK
                                                          : WIFI_TARGET_SAVED;
    return true;
  }
  if (savedOk) {
    *target = WIFI_TARGET_SAVED; // only configured; retry it
    return true;
  }
  if (fallbackOk) {
    *target = WIFI_TARGET_FALLBACK; // only configured; retry it
    return true;
  }
  return false;
}

static bool connectToWifi(const char *ssid, const char *password,
                          unsigned long timeoutMs, WifiTarget target) {
  if (ssid == nullptr || strlen(ssid) == 0)
    return false;

  Serial.print(F("[INFO] Connecting to Wi-Fi SSID: "));
  Serial.println(ssid); // Never print passwords.
  WiFi.mode(WIFI_STA);
  WiFi.disconnect();
  delay(300);

  Serial.println(F("[INFO] Scanning Wi-Fi networks (including hidden)..."));
  int networkCount = WiFi.scanNetworks(false, true);
  bool ssidFound = false;
  if (networkCount < 0) {
    Serial.print(F("[WARN] Wi-Fi scan failed, code: "));
    Serial.println(networkCount);
    networkCount = 0;
  }
  for (int i = 0; i < networkCount; i++) {
    String foundSsid = WiFi.SSID(i);
    bool exactMatch =
        (strcmp(foundSsid.c_str(), ssid) == 0); // exact, case-sensitive
    if (exactMatch)
      ssidFound = true;
    Serial.print(F("[INFO] Scan["));
    Serial.print(i);
    Serial.print(F("] SSID="));
    if (foundSsid.length() == 0) {
      Serial.print(F("<empty>"));
    } else {
      Serial.print(foundSsid);
    }
    Serial.print(F(" | RSSI="));
    Serial.print(WiFi.RSSI(i));
    Serial.print(F(" dBm | CH="));
    Serial.print(WiFi.channel(i));
    Serial.print(F(" | ENC="));
    Serial.println(encryptionTypeName(WiFi.encryptionType(i)));
  }
  Serial.print(F("[INFO] Total networks detected: "));
  Serial.println(networkCount);
  Serial.print(F("[INFO] Exact target SSID found: "));
  Serial.println(ssidFound ? F("YES") : F("NO"));
  WiFi.scanDelete();

  WiFi.begin(ssid, password);

  unsigned long start = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - start < timeoutMs) {
    delay(250);
  }

  if (WiFi.status() == WL_CONNECTED) {
    activeWifiTarget = target;
    // A successful connection starts a fresh cycle at the saved network.
    wifiNextTarget = WIFI_TARGET_SAVED;
    wifiAttemptsInCycle = 0;
    wifiConsecutiveFailedCycles = 0;
    lastWifiAttemptMs = millis();
    configFetchPending =
        true; // immediate fetch, especially after fallback recovery
    Serial.print(F("[INFO] Wi-Fi connected via "));
    Serial.print(wifiTargetName(target));
    Serial.print(F(" (SSID: "));
    Serial.print(WiFi.SSID());
    Serial.println(F(")"));
    Serial.print(F("[INFO] IP address: "));
    Serial.println(WiFi.localIP().toString());
    Serial.print(F("[INFO] RSSI (dBm): "));
    Serial.println(WiFi.RSSI());
    return true;
  }

  Serial.print(F("[WARN] Wi-Fi connection failed for SSID: "));
  Serial.println(ssid);
  printWifiFailureDiagnostics();
  return false;
}

static bool ensureWifiConnected() {
  if (WiFi.status() == WL_CONNECTED) return true;
  if (millis() - lastWifiAttemptMs < WIFI_RETRY_DELAY_MS) return false;

  WifiTarget target;
  if (!takeNextWifiTarget(&target)) {
    // Throttle the "nothing configured" warning with the normal retry delay.
    lastWifiAttemptMs = millis();
    Serial.println(
        F("[WARN] No Wi-Fi network configured (saved and fallback are both empty)"));
    return false;
  }

  Serial.print(F("[INFO] Wi-Fi not connected; attempting "));
  Serial.print(wifiTargetName(target));
  Serial.print(F(" Wi-Fi (SSID: "));
  Serial.print(wifiTargetSsid(target));
  Serial.println(F(")"));

  const bool connected =
      connectToWifi(wifiTargetSsid(target), wifiTargetPassword(target),
                    WIFI_CONNECT_TIMEOUT_MS, target);

  // Stamp after the attempt so WIFI_RETRY_DELAY_MS always elapses between
  // attempts, even when the connect attempt itself consumed the full timeout.
  lastWifiAttemptMs = millis();

  if (connected) return true;

  wifiAttemptsInCycle++;
  const int configured = wifiConfiguredTargetCount();
  if (wifiAttemptsInCycle >= configured) {
    wifiConsecutiveFailedCycles++;
    Serial.print(F("[WARN] Full Wi-Fi cycle failed ("));
    Serial.print(wifiConsecutiveFailedCycles);
    Serial.println(F(" consecutive cycle(s); starting next cycle"));
    wifiAttemptsInCycle = 0;
  } else {
    Serial.println(
        F("[WARN] Wi-Fi attempt failed; trying next network in cycle"));
  }
  return false;
}

static String buildConfigUrl() {
  String url;
  const size_t portReserve =
      (API_HTTP_PORT > 0) ? 6 : 0; // ":" + up to 5 digits
  url.reserve(strlen(API_BASE_URL) + portReserve +
              strlen(API_CONFIG_PATH_PREFIX) + deviceId.length() + 1);
  url = API_BASE_URL;
  if (API_HTTP_PORT > 0) {
    url += ':';
    url += String(API_HTTP_PORT);
  }
  url += API_CONFIG_PATH_PREFIX;
  url += deviceId;
  return url;
}

static bool parseConfigResponse(HTTPClient &http, String &newSsid,
                                String &newPassword, String &newStatus,
                                String &newDeviceKey) {
  String payload = http.getString();
  if (payload.length() == 0) {
    Serial.println(F("[WARN] Empty config response"));
    return false;
  }

  StaticJsonDocument<1024> doc;
  DeserializationError err = deserializeJson(doc, payload);
  if (err) {
    Serial.print(F("[WARN] Malformed config JSON: "));
    Serial.println(err.c_str());
    return false;
  }

  if (!(doc["success"] | false)) {
    Serial.println(F("[WARN] Backend reported failure"));
    return false;
  }

  JsonObject data = doc["data"];
  if (data.isNull()) {
    Serial.println(F("[WARN] Missing config data"));
    return false;
  }

  const char *id = data["deviceId"];
  const char *ssid = data["ssid"];
  const char *pass = data["password"];
  const char *status = data["d_status"];
  const char *key = data["deviceKey"];

  if (id == nullptr || strcmp(id, deviceId.c_str()) != 0) {
    Serial.println(F("[WARN] Config device ID mismatch"));
    return false;
  }
  if (ssid == nullptr || strlen(ssid) == 0) {
    Serial.println(F("[WARN] Config SSID missing"));
    return false;
  }
  // Reject empty password too: valid saved credentials must never be
  // overwritten by empty fields.
  if (pass == nullptr || strlen(pass) == 0) {
    Serial.println(F("[WARN] Config password missing"));
    return false;
  }
  if (status == nullptr || !isValidStatus(String(status))) {
    Serial.println(F("[WARN] Invalid config switch status"));
    return false;
  }

  newSsid = String(ssid);
  newPassword = String(pass);
  newStatus = String(status);
  newDeviceKey = (key != nullptr && strlen(key) > 0) ? String(key) : String("");
  return true;
}

static int performConfigRequest(bool useDeviceKey, String &newSsid,
                                String &newPassword, String &newStatus,
                                String &newDeviceKey) {
  if (WiFi.status() != WL_CONNECTED)
    return CONFIG_FETCH_NETWORK_ERROR;

  // Normal device communication uses plain HTTP (WiFiClient, not
  // WiFiClientSecure). No time sync needed for HTTP. No TLS initialization.
  WiFiClient client;
  HTTPClient http;
  http.setTimeout(HTTP_REQUEST_TIMEOUT_MS);
  // Never follow redirects (e.g. HTTP->HTTPS). Redirects can silently introduce
  // TLS or send requests to unexpected hosts; we handle them explicitly.
  http.setFollowRedirects(HTTPC_DISABLE_FOLLOW_REDIRECTS);

  String url = buildConfigUrl();
  logNetworkDiagnostics("config-request-begin");
  logHeapCheckpoint("config-request", "before-begin");
  Serial.print(F("[INFO] Config auth mode: "));
  Serial.println(useDeviceKey ? F("device-key") : F("bootstrap"));
  if (!http.begin(client, url)) {
    Serial.println(F("[ERROR] Could not start config request"));
    logHeapCheckpoint("config-request", "after-begin-failed");
    return CONFIG_FETCH_NETWORK_ERROR;
  }
  HttpClientGuard httpGuard(http);
  logHeapCheckpoint("config-request", "after-begin");

  // Collect Location header for redirect diagnostics only (no secrets).
  const char *headerKeys[] = {"Location"};
  http.collectHeaders(headerKeys, 1);

  // Send auth over plain HTTP using the established header names.
  // Security tradeoff: credentials are exposed on LAN HTTP traffic; never log
  // values.
  if (useDeviceKey) {
    // Permanent HTTP device key for normal config polling.
    if (savedDeviceKey.length() == 0) {
      Serial.println(
          F("[WARN] Device key missing; cannot send device-key request"));
      return CONFIG_FETCH_KEY_REJECTED;
    }
    http.addHeader("X-ESP-Device-Key", savedDeviceKey);
  } else {
    // Bootstrap rotates the key; the raw key is returned once and saved on
    // success. ESP_BOOTSTRAP_KEY must match backend app.esp.bootstrap-key.
    if (strlen(ESP_BOOTSTRAP_KEY) == 0) {
      Serial.println(
          F("[WARN] Bootstrap key not configured; bootstrap request skipped"));
      return CONFIG_FETCH_NETWORK_ERROR;
    }
    http.addHeader("X-ESP-Bootstrap-Key", ESP_BOOTSTRAP_KEY);
  }

  int code = http.GET();
  if (code < 0) {
    Serial.print(F("[ERROR] HTTPClient error: "));
    Serial.println(HTTPClient::errorToString(code));
    Serial.print(F("[ERROR] Request URL: "));
    Serial.println(url);
    logNetworkDiagnostics("config-request-failed");
    logHeapCheckpoint("config-request", "after-get-failed");
    return CONFIG_FETCH_NETWORK_ERROR;
  }
  if (code != 200) {
    Serial.print(F("[WARN] Config request failed, HTTP code: "));
    Serial.println(code);
    if (code == 301 || code == 302 || code == 307 || code == 308) {
      String location = http.header("Location");
      Serial.print(F("[WARN] Redirect detected (not followed). Location: "));
      Serial.println(location.length() > 0 ? location : String("(missing)"));
      Serial.println(F("[WARN] Normal relay polling stays on HTTP; fix "
                       "server/proxy redirect configuration"));
    }
    logNetworkDiagnostics("config-request-non200");
    logHeapCheckpoint("config-request", "after-get-non200");
    if (code == 401)
      return CONFIG_FETCH_KEY_REJECTED;
    if (code == 404)
      return CONFIG_FETCH_DEVICE_UNKNOWN;
    return CONFIG_FETCH_NETWORK_ERROR;
  }

  logNetworkDiagnostics("config-request-success");
  logHeapCheckpoint("config-request", "after-get-success");
  if (!parseConfigResponse(http, newSsid, newPassword, newStatus,
                           newDeviceKey)) {
    logHeapCheckpoint("config-request", "after-parse-failed");
    return CONFIG_FETCH_INVALID_PAYLOAD;
  }
  logHeapCheckpoint("config-request", "after-parse-success");
  return CONFIG_FETCH_OK;
}

static int fetchDeviceConfig(String &newSsid, String &newPassword,
                             String &newStatus, String &newDeviceKey) {
  // Normal polling uses the issued device key and never rotates it.
  // Bootstrap is used only when there is no usable key or the backend rejects
  // the key. A rejected key must not be retried until a successful bootstrap
  // rotates/saves a new one.
  if (savedDeviceKey.length() > 0 && !deviceKeyRejected) {
    int result = performConfigRequest(true, newSsid, newPassword, newStatus,
                                      newDeviceKey);
    if (result == CONFIG_FETCH_OK)
      return result;
    if (result == CONFIG_FETCH_KEY_REJECTED) {
      deviceKeyRejected = true;
      Serial.println(
          F("[WARN] Device key rejected; trying bootstrap recovery"));
      // fall through to bootstrap
    } else {
      // Network/invalid-payload/device-unknown: do not fall back to bootstrap.
      return result;
    }
  }

  if (savedDeviceKey.length() == 0) {
    Serial.println(F("[INFO] Device key not provisioned; attempting bootstrap "
                     "config fetch"));
  } else {
    Serial.println(F("[INFO] Attempting bootstrap config fetch"));
  }

  // Bootstrap rotates the key server-side; the raw key is returned once and
  // saved on success.
  int bootstrapResult = performConfigRequest(false, newSsid, newPassword,
                                             newStatus, newDeviceKey);
  if (bootstrapResult == CONFIG_FETCH_KEY_REJECTED) {
    Serial.println(F("[WARN] Bootstrap key rejected by backend; check "
                     "ESP_BOOTSTRAP_KEY/app.esp.bootstrap-key"));
  }
  return bootstrapResult;
}

static void processConfigResponse(const String &newSsid,
                                  const String &newPassword,
                                  const String &newStatus,
                                  const String &newDeviceKey) {
  String nextSsid = (newSsid.length() > 0) ? newSsid : savedSsid;
  String nextPassword =
      (newPassword.length() > 0) ? newPassword : savedPassword;
  String nextStatus = isValidStatus(newStatus) ? newStatus : lastStatus;
  String nextKey = (newDeviceKey.length() > 0) ? newDeviceKey : savedDeviceKey;

  if (nextSsid.length() == 0 || nextPassword.length() == 0 ||
      nextKey.length() == 0 || !isValidStatus(nextStatus)) {
    Serial.println(F("[WARN] Incomplete config response ignored"));
    return;
  }

  bool credsChanged = (nextSsid != savedSsid || nextPassword != savedPassword);
  bool keyChanged =
      (newDeviceKey.length() > 0 && newDeviceKey != savedDeviceKey);
  bool statusChanged = (nextStatus != lastStatus);
  bool saveSucceeded = false;

  if (credsChanged || keyChanged) {
    // Credentials/device-key changes are persisted immediately (atomic save).
    saveSucceeded = saveConfig(nextSsid, nextPassword, nextKey, nextStatus);
    if (saveSucceeded) {
      savedSsid = nextSsid;
      savedPassword = nextPassword;
      savedDeviceKey = nextKey;
      lastPersistedStatus = nextStatus;
      statusSavePending = false;
      if (newDeviceKey.length() > 0)
        deviceKeyRejected = false;
    } else {
      Serial.println(F("[WARN] Could not persist updated config"));
    }
  } else if (statusChanged) {
    // Status-only changes: apply GPIO immediately and persist debounced.
    if (newDeviceKey.length() > 0)
      deviceKeyRejected = false;
  } else if (newDeviceKey.length() > 0) {
    deviceKeyRejected = false;
  }

  if (credsChanged && saveSucceeded) {
    Serial.println(F("[INFO] Wi-Fi credentials changed; restarting"));
    delay(100);
    ESP.restart();
    return;
  }

  // Status-only/config changes update GPIOs immediately, without restart.
  applyDeviceStatus(nextStatus);
  if (statusChanged && !(credsChanged || keyChanged)) {
    scheduleRelayStatusSave("config-poll");
  }
}

static void pollConfiguration() {
  String newSsid, newPassword, newStatus, newDeviceKey;
  logNetworkDiagnostics("poll-configuration-start");
  int result = fetchDeviceConfig(newSsid, newPassword, newStatus, newDeviceKey);

  if (result == CONFIG_FETCH_OK) {
    // A successful bootstrap response includes a new device key;
    // processConfigResponse() persists it and clears deviceKeyRejected when
    // newDeviceKey is present.
    processConfigResponse(newSsid, newPassword, newStatus, newDeviceKey);
  } else if (result == CONFIG_FETCH_INVALID_PAYLOAD) {
    Serial.println(F("[WARN] Ignoring invalid configuration payload"));
  } else if (result == CONFIG_FETCH_DEVICE_UNKNOWN) {
    Serial.println(F("[WARN] Device is not registered on the backend"));
  } else {
    Serial.println(
        F("[INFO] Backend unavailable; preserving last relay states"));
  }

  lastPollMs = millis();
  configFetchPending = false;
}

static String htmlEscape(const String &input) {
  String out;
  out.reserve(input.length() + 8);
  for (size_t i = 0; i < input.length(); i++) {
    char c = input.charAt(i);
    switch (c) {
    case '&':
      out += F("&amp;");
      break;
    case '<':
      out += F("&lt;");
      break;
    case '>':
      out += F("&gt;");
      break;
    case '"':
      out += F("&quot;");
      break;
    case '\'':
      out += F("&#39;");
      break;
    default:
      out += c;
      break;
    }
  }
  return out;
}

static const char CONFIG_PAGE_HTML[] PROGMEM = R"HTML(<!doctype html>
<html lang="en"><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>ESP8266 Device Info</title>
<style>
body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#f6f8fa;color:#1f2937;margin:0;padding:16px}
.card{max-width:720px;margin:0 auto;background:#fff;border:1px solid #dbe2ea;border-radius:12px;padding:20px;box-shadow:0 1px 2px rgba(0,0,0,.04)}
h1{margin:0 0 8px;font-size:1.4rem}p.sub{margin:0 0 16px;color:#5b6775}
.idbox{background:#f0f7ff;border:1px solid #bfd7ff;border-radius:10px;padding:14px;margin:12px 0}
.label{font-size:.85rem;color:#5b6775;margin-bottom:6px}
.id{font-size:1.35rem;font-weight:700;word-break:break-all;color:#0b3d91}
.row{display:flex;gap:10px;flex-wrap:wrap;align-items:center;margin-top:10px}
button{background:#0b63ce;color:#fff;border:0;border-radius:8px;padding:10px 14px;font-size:.95rem;cursor:pointer}
button:active{opacity:.9}.muted{color:#5b6775;font-size:.9rem}
table{width:100%;border-collapse:collapse;margin-top:14px}
td{padding:10px 6px;border-top:1px solid #e7edf3;vertical-align:top}
td.k{width:42%;color:#5b6775}.ok{color:#157347}.bad{color:#b42318}
@media (max-width:480px){.id{font-size:1.1rem}td{display:block;width:auto;padding:6px 0}.k{padding-bottom:0;border-top:1px solid #e7edf3}}
</style></head><body>
<div class="card">
  <h1>ESP8266 Device Info</h1>
  <p class="sub">Local device information page. Refreshes Wi-Fi details every 10 seconds.</p>
  <div class="idbox">
    <div class="label">Device ID (use this when registering the device)</div>
    <div id="deviceId" class="id">__DEVICE_ID__</div>
    <div class="row">
      <button id="copyBtn" type="button">Copy Device ID</button>
      <span id="copyMsg" class="muted"></span>
    </div>
  </div>
  <table>
    <tr><td class="k">Hostname</td><td id="hostname">__HOSTNAME__</td></tr>
    <tr><td class="k">Wi-Fi SSID</td><td id="ssid">__SSID__</td></tr>
    <tr><td class="k">IP Address</td><td id="ip">__IP__</td></tr>
    <tr><td class="k">Wi-Fi Signal (RSSI)</td><td id="rssi">__RSSI__</td></tr>
    <tr><td class="k">Wi-Fi Status</td><td id="wstatus">__WIFI_STATUS__</td></tr>
    <tr><td class="k">Firmware Version</td><td id="fw">__FW__</td></tr>
  </table>
  <p class="muted" id="updated">Last updated: just now</p>
</div>
<script>
const idEl=document.getElementById('deviceId');
const msg=document.getElementById('copyMsg');
function setMsg(t){msg.textContent=t;setTimeout(()=>{if(msg.textContent===t)msg.textContent='';},2000);}
function fallbackCopy(text){
  const ta=document.createElement('textarea');ta.value=text;ta.setAttribute('readonly','');
  ta.style.position='absolute';ta.style.left='-9999px';document.body.appendChild(ta);
  ta.select();ta.setSelectionRange(0,text.length);let ok=false;
  try{ok=document.execCommand('copy');}catch(e){ok=false;}
  document.body.removeChild(ta);return ok;
}
document.getElementById('copyBtn').addEventListener('click',async()=>{
  const text=idEl.textContent.trim();
  if(navigator.clipboard&&navigator.clipboard.writeText){
    try{await navigator.clipboard.writeText(text);setMsg('Copied');return;}catch(e){}
  }
  setMsg(fallbackCopy(text)?'Copied':'Copy failed');
});
async function refresh(){
  try{
    const r=await fetch('/config/status',{cache:'no-store'});
    if(!r.ok) return;
    const d=await r.json();
    if(d.deviceId) idEl.textContent=d.deviceId;
    document.getElementById('hostname').textContent=d.hostname||'';
    document.getElementById('ssid').textContent=d.ssid||'';
    document.getElementById('ip').textContent=d.ip||'';
    document.getElementById('rssi').textContent=(d.rssi!==undefined&&d.rssi!==null)?(d.rssi+' dBm'):'';
    document.getElementById('wstatus').textContent=d.wifiStatus||'';
    document.getElementById('fw').textContent=d.firmwareVersion||'';
    document.getElementById('updated').textContent='Last updated: '+new Date().toLocaleTimeString();
  }catch(e){}
}
setInterval(refresh,10000);
</script>
</body></html>)HTML";

static String jsonEscape(const String &input) {
  String out;
  out.reserve(input.length() + 8);
  for (size_t i = 0; i < input.length(); i++) {
    char c = input.charAt(i);
    switch (c) {
    case '\\': out += F("\\\\"); break;
    case '"':  out += F("\\\""); break;
    case '\n': out += F("\\n"); break;
    case '\r': out += F("\\r"); break;
    case '\t': out += F("\\t"); break;
    default:
      if (static_cast<uint8_t>(c) < 0x20) {
        // drop control chars
      } else {
        out += c;
      }
      break;
    }
  }
  return out;
}

static void handleConfigStatus() {
  String ssid = (WiFi.status() == WL_CONNECTED) ? WiFi.SSID() : String("");
  String ip = WiFi.localIP().toString();
  String json;
  json.reserve(192);
  json += F("{\"deviceId\":\"");
  json += jsonEscape(deviceId);
  json += F("\",\"hostname\":\"HomeAutomationESP-");
  json += jsonEscape(deviceId);
  json += F("\",\"ssid\":\"");
  json += jsonEscape(ssid);
  json += F("\",\"ip\":\"");
  json += jsonEscape(ip);
  json += F("\",\"rssi\":");
  json += String((WiFi.status() == WL_CONNECTED) ? WiFi.RSSI() : 0);
  json += F(",\"wifiStatus\":\"");
  json += jsonEscape(String(wifiStatusName(WiFi.status())));
  json += F("\",\"firmwareVersion\":\"");
  json += String(FIRMWARE_VERSION);
  json += F("\"}");
  elegantOtaServer.send(200, "application/json; charset=utf-8", json);
}

static void handleConfigPage() {
  String page = FPSTR(CONFIG_PAGE_HTML);
  page.replace(F("__DEVICE_ID__"), htmlEscape(deviceId));
  page.replace(F("__HOSTNAME__"), htmlEscape(String("HomeAutomationESP-") + deviceId));
  String ssid = (WiFi.status() == WL_CONNECTED) ? WiFi.SSID() : String("(not connected)");
  page.replace(F("__SSID__"), htmlEscape(ssid));
  page.replace(F("__IP__"), htmlEscape(WiFi.localIP().toString()));
  page.replace(F("__RSSI__"), (WiFi.status() == WL_CONNECTED) ? (String(WiFi.RSSI()) + " dBm") : String("N/A"));
  page.replace(F("__WIFI_STATUS__"), htmlEscape(String(wifiStatusName(WiFi.status()))));
  page.replace(F("__FW__"), htmlEscape(String(FIRMWARE_VERSION)));
  elegantOtaServer.send(200, "text/html; charset=utf-8", page);
}

static void initDeviceInfoRoutes() {
  elegantOtaServer.on("/config", HTTP_GET, handleConfigPage);
  elegantOtaServer.on("/config/status", HTTP_GET, handleConfigStatus);
}

static void initArduinoOta() {
  // Hostname makes the ESP discoverable on the LAN (mDNS / OTA target).
  String otaHostname = "HomeAutomationESP-" + deviceId;
  ArduinoOTA.setHostname(otaHostname.c_str());
  ArduinoOTA.setPassword(OTA_PASSWORD);

  ArduinoOTA.onStart([]() {
    Serial.println(F("[OTA] Start"));
  });
  ArduinoOTA.onEnd([]() {
    Serial.println(F("[OTA] End"));
  });
  ArduinoOTA.onProgress([](unsigned int progress, unsigned int total) {
    // Feed watchdog during flash writes; do not touch relays or TCP.
    ESP.wdtFeed();
    Serial.print(F("[OTA] Progress: "));
    Serial.print(total ? (progress * 100UL) / total : 0);
    Serial.println(F("%"));
  });
  ArduinoOTA.onError([](ota_error_t error) {
    Serial.print(F("[OTA] Error["));
    Serial.print(error);
    Serial.print(F("]: "));
    if (error == OTA_AUTH_ERROR)
      Serial.println(F("Auth Failed"));
    else if (error == OTA_BEGIN_ERROR)
      Serial.println(F("Begin Failed"));
    else if (error == OTA_CONNECT_ERROR)
      Serial.println(F("Connect Failed"));
    else if (error == OTA_RECEIVE_ERROR)
      Serial.println(F("Receive Failed"));
    else if (error == OTA_END_ERROR)
      Serial.println(F("End Failed"));
  });

  ArduinoOTA.begin();
}

/** Configure and start the shared port-80 web server.
 *  Registers /config device-info routes. Registers ElegantOTA at /update only
 *  when ELEGANTOTA_PASSWORD is non-empty. Uses the existing synchronous
 *  ESP8266WebServer (ELEGANTOTA_USE_ASYNC_WEBSERVER=0) so no additional async
 *  TCP stack is created alongside the persistent TCP client. Never touches TCP
 *  or relay state. */
static void initWebServer() {
  if (webServerStarted) return;

  initDeviceInfoRoutes();

  if (strlen(ELEGANTOTA_PASSWORD) == 0) {
    Serial.println(
        F("[ElegantOTA] ELEGANTOTA_PASSWORD not set; portal disabled"));
  } else {
    // Empty username + non-empty password enables HTTP Basic Auth in ElegantOTA.
    ElegantOTA.begin(&elegantOtaServer, "", ELEGANTOTA_PASSWORD);

    ElegantOTA.onStart([]() {
      elegantOtaLastDecile = 0;
      ESP.wdtFeed();
      Serial.println(F("[ElegantOTA] Start"));
    });
    ElegantOTA.onProgress([](size_t current, size_t total) {
      ESP.wdtFeed();
      unsigned int percent =
          total ? static_cast<unsigned int>((current * 100UL) / total) : 0;
      unsigned int decile = percent / 10;
      if (decile > elegantOtaLastDecile) {
        elegantOtaLastDecile = decile;
        Serial.print(F("[ElegantOTA] Progress: "));
        Serial.print(decile * 10);
        Serial.println(F("%"));
      }
    });
    ElegantOTA.onEnd([](bool success) {
      Serial.println(success ? F("[ElegantOTA] End: Success")
                             : F("[ElegantOTA] End: Failed"));
    });
    elegantOtaInitialized = true;
  }

  elegantOtaServer.begin();
  webServerStarted = true;
  Serial.print(F("[Web] Ready at http://"));
  Serial.print(WiFi.localIP().toString());
  Serial.println(F("/config"));
  if (elegantOtaInitialized) {
    Serial.print(F("[ElegantOTA] Ready at http://"));
    Serial.print(WiFi.localIP().toString());
    Serial.println(F("/update"));
  }
}

// -----------------------------------------------------------------------------
// Arduino entry points
// -----------------------------------------------------------------------------

void setup() {
  Serial.begin(115200);
  delay(100);
  Serial.print(F("[INFO] Reset reason: "));
  Serial.println(ESP.getResetReason());

  Serial.print(F("[FIRMWARE]: "));
  Serial.print(FIRMWARE_VERSION);
  WiFi.mode(WIFI_STA); // ensure factory Wi-Fi API is active before reading MAC
  deviceId = generateDeviceId();
  Serial.print(F("[INFO] Device ID: "));
  Serial.println(deviceId);
  Serial.println(F("[INFO] Booting ESP8266 firmware"));

  initRelayPins();

  if (!initLittleFs()) {
    Serial.println(F("[WARN] Continuing without persistent config"));
  }

  bool configLoaded =
      loadConfig(savedSsid, savedPassword, savedDeviceKey, lastStatus);
  lastPersistedStatus = configLoaded ? lastStatus : String("0000");

  // TEMP DIAGNOSTIC (remove after debugging HTTP 401): load existing
  // /esp_config.json using the current configuration-loading code and report
  // field presence/lengths only. No values, no writes, no FS reset/erase, no
  // behavior changes.
  {
    Serial.println(
        F("[DIAG] --- saved /esp_config.json diagnostic (no secrets) ---"));
    Serial.print(F("[DIAG] LittleFS mounted: "));
    Serial.println(fsMounted ? F("YES") : F("NO"));
    bool configExists = fsMounted && LittleFS.exists(CONFIG_FILE);
    Serial.print(F("[DIAG] /esp_config.json exists: "));
    Serial.println(configExists ? F("YES") : F("NO"));

    String dSsid, dPass, dKey, dStatus;
    bool dLoaded =
        loadConfig(dSsid, dPass, dKey, dStatus); // read-only load into temps
    Serial.print(F("[DIAG] loadConfig(/esp_config.json) valid: "));
    Serial.println(dLoaded ? F("YES") : F("NO"));
    Serial.print(F("[DIAG] ssid field present: "));
    Serial.println((dLoaded && dSsid.length() > 0) ? F("YES") : F("NO"));
    Serial.print(F("[DIAG] password field present: "));
    Serial.println((dLoaded && dPass.length() > 0) ? F("YES") : F("NO"));
    Serial.print(F("[DIAG] deviceKey field present: "));
    Serial.println((dLoaded && dKey.length() > 0) ? F("YES") : F("NO"));
    Serial.print(F("[DIAG] deviceKey length: "));
    Serial.println((dLoaded && dKey.length() > 0) ? (int)dKey.length() : 0);
    Serial.print(F("[DIAG] loadConfig() result (startup): "));
    Serial.println(configLoaded ? F("VALID") : F("NOT LOADED/INVALID"));
    Serial.println(F("[DIAG] --- end diagnostic ---"));
  }

  // Restore the last valid status before any network activity; malformed status
  // is never applied.
  applyDeviceStatus(configLoaded ? lastStatus : String("0000"));

  // Use the same cycle helper as runtime so boot ordering and recovery share
  // one code path. A fresh boot starts at the saved target; if that fails the
  // boot continues with the next target in the cycle.
  bool connected = false;
  WifiTarget bootTarget;
  if (takeNextWifiTarget(&bootTarget)) {
    connected = connectToWifi(wifiTargetSsid(bootTarget),
                              wifiTargetPassword(bootTarget),
                              WIFI_CONNECT_TIMEOUT_MS, bootTarget);
  }
  if (!connected && wifiConfiguredTargetCount() > 1) {
    WifiTarget nextTarget;
    if (takeNextWifiTarget(&nextTarget)) {
      Serial.println(F("[INFO] Trying next Wi-Fi network in cycle"));
      // Keep the same inter-attempt spacing as runtime recovery.
      delay(WIFI_RETRY_DELAY_MS);
      connected = connectToWifi(wifiTargetSsid(nextTarget),
                                wifiTargetPassword(nextTarget),
                                WIFI_CONNECT_TIMEOUT_MS, nextTarget);
    }
  }
  if (!connected) {
    Serial.println(
        F("[WARN] No Wi-Fi connection; will retry after the backoff delay"));
  }

  // First poll is due immediately after Wi-Fi becomes available.
  configFetchPending = true;
  lastPollMs = 0;
  lastWifiAttemptMs = millis();

  // Start persistent TCP client (auth uses existing permanent device key).
  tcpClient.begin(deviceId, savedDeviceKey);
  tcpClientBegun = true;

  // ArduinoOTA (LAN only). Requires Wi-Fi and a non-empty password.
  // Do not disconnect TCP or touch relays; OTA runs alongside normal operation.
  if (strlen(OTA_PASSWORD) == 0) {
    Serial.println(F("[WARN] OTA_PASSWORD is empty; ArduinoOTA disabled (refusing unauthenticated OTA)"));
  } else if (WiFi.status() == WL_CONNECTED) {
    initArduinoOta();
    otaInitialized = true;
    Serial.print(F("[OTA] ArduinoOTA ready. Hostname: HomeAutomationESP-"));
    Serial.println(deviceId);
  } else {
    Serial.println(F("[INFO] Wi-Fi not connected; ArduinoOTA will start after Wi-Fi connects"));
  }

  // Shared port-80 web server (LAN only): /config device info page and
  // ElegantOTA /update (when password configured). Same Wi-Fi gate; no TCP
  // disconnect or relay changes.
  if (strlen(ELEGANTOTA_PASSWORD) == 0) {
    Serial.println(F("[WARN] ELEGANTOTA_PASSWORD is empty; ElegantOTA disabled (refusing unauthenticated OTA)"));
  }
  if (WiFi.status() == WL_CONNECTED) {
    initWebServer();
  } else {
    Serial.println(F("[INFO] Wi-Fi not connected; /config and ElegantOTA will start after Wi-Fi connects"));
  }
}

void loop() {
  // Start ArduinoOTA on first Wi-Fi connection if deferred from setup().
  if (!otaInitialized && strlen(OTA_PASSWORD) > 0 &&
      WiFi.status() == WL_CONNECTED) {
    initArduinoOta();
    otaInitialized = true;
    Serial.print(F("[OTA] ArduinoOTA ready. Hostname: HomeAutomationESP-"));
    Serial.println(deviceId);
  }

  // Service OTA first on every loop pass (non-blocking unless a flash is active).
  ArduinoOTA.handle();

  // Start shared web server on first Wi-Fi connection if deferred from setup(),
  // then service /config and ElegantOTA requests plus ElegantOTA's safe-reboot
  // scheduler. No blocking delay.
  if (WiFi.status() == WL_CONNECTED) {
    if (!webServerStarted) {
      initWebServer();
    } else {
      elegantOtaServer.handleClient();
      if (elegantOtaInitialized) {
        ElegantOTA.loop();
      }
    }
  }

  if (WiFi.status() != WL_CONNECTED) {
    if (!ensureWifiConnected()) {
      delay(200);
      return;
    }
  }

  unsigned long now = millis();
  if (configFetchPending || now - lastPollMs >= POLL_INTERVAL_MS) {
    pollConfiguration();
    // Yield briefly after config polling to allow background housekeeping.
    yield();
    delay(50);
    logHeapCheckpoint("loop", "after-poll-configuration");
  }

  // Maintain persistent TCP connection (non-blocking state machine).
  if (tcpClientBegun) {
    // Keep TCP client device key in sync if bootstrap rotated it.
    tcpClient.setDeviceKey(savedDeviceKey);
    tcpClient.loop(WiFi.status() == WL_CONNECTED);

    // Apply authoritative DB status pushed by backend after AUTH (offline
    // catch-up). This takes precedence over publishing local status on
    // reconnect.
    String syncedStatus;
    if (tcpClient.pollSyncStatus(syncedStatus)) {
      if (isValidStatus(syncedStatus)) {
        Serial.print(F("[TCP] Applying SYNC_STATUS: "));
        Serial.println(syncedStatus);
        applyDeviceStatus(syncedStatus);
        lastPublishedStatus =
            lastStatus; // avoid immediate re-publish of synced state
        tcpClient.clearStatusDirty();
        // Persist latest authoritative state after reboot-sync; debounced/no-op if unchanged.
        scheduleRelayStatusSave("sync-status");
      } else {
        Serial.println(F("[TCP] Ignoring invalid SYNC_STATUS"));
      }
    }

    // Publish local status when explicitly marked dirty (e.g. local apply path
    // needs reporting).
    if (tcpClient.isAuthenticated() &&
        (tcpClient.statusDirty() || lastPublishedStatus != lastStatus)) {
      if (tcpClient.publishRelayStatus(lastStatus)) {
        lastPublishedStatus = lastStatus;
        tcpClient.clearStatusDirty();
      }
    }

    // Apply relay commands received over TCP.
    TcpRelayCommand cmd;
    if (tcpClient.pollCommand(cmd)) {
      // 1) Validate + apply GPIO immediately (highest priority).
      if (!isValidStatus(lastStatus))
        lastStatus = "0000";
      String updated = lastStatus;
      int idx = cmd.relay - 1;
      if (idx >= 0 && idx < 4) {
        updated.setCharAt(idx, cmd.on ? '1' : '0');
      }
      applyDeviceStatus(updated);

      // 2) Report actual relay state over existing TCP protocol.
      bool published = tcpClient.publishRelayStatus(lastStatus, cmd.commandId);

      // 3) ACK after GPIO application (do not wait for flash persistence).
      tcpClient.publishCommandAck(cmd.commandId, published,
                                  published ? "" : "Status publish failed");
      if (published) {
        lastPublishedStatus = lastStatus;
        tcpClient.clearStatusDirty();
      }

      // 4) Persist latest state asynchronously with debounce (non-blocking).
      scheduleRelayStatusSave("tcp-command");
    }
  }

  // Persist relay state outside command/TCP callback path; non-blocking.
  persistRelayStatusIfDue();

  // Lightweight yield to feed WiFi stack / watchdog. No blocking long delay.
  delay(10);
  yield();
}
