#ifndef OTA_UPDATE_H
#define OTA_UPDATE_H

// -----------------------------------------------------------------------------
// Secure OTA helper shared by PlatformIO src/main.cpp and the legacy .ino.
//
// Flow:
//   1. GET /api/esp/ota/{deviceId}/check using existing ESP headers.
//   2. Download the approved binary from the returned URL.
//   3. Verify SHA-256 and the publisher RSA signature before installing.
//   4. Report progress/result and reboot only after a valid image.
//
// Production (OTA_USE_HTTPS=1, default): HTTPS with X509 trust anchors, BearSSL
// hostname validation, and NTP time sync. No insecure TLS fallback.
// Local trusted LAN testing (OTA_USE_HTTPS=0): plain HTTP to the configured
// local backend only. SHA-256 and RSA signature verification still run before
// installation.
//
// NOTE: [OTA][DIAG] lines are temporary diagnostics for the missing-OTA-output
// issue. Remove them once the OTA check path has been confirmed.
// -----------------------------------------------------------------------------

#include <Arduino.h>
#include <ArduinoJson.h>
#include <ESP8266HTTPClient.h>
#include <WiFiClient.h>
#include <Updater.h>
#include <strings.h>

#if OTA_USE_HTTPS
#include <WiFiClientSecure.h>
#include <BearSSLHelpers.h>
#include <time.h>
#endif

#include "ota_config.h"

// Forward declaration: defined in main.cpp
static const char *wifiStatusName(wl_status_t status);

/**
 * Logs network and heap diagnostics for a given label.
 * Captures Wi-Fi status, RSSI, IP, and heap metrics to help correlate
 * intermittent HTTPS failures with connectivity or memory pressure.
 * Uses only F() macros to avoid dynamic allocation.
 */
static void logNetworkDiagnostics(const char *label) {
  Serial.print(F("[NET]["));
  Serial.print(label);
  Serial.print(F("] WiFi="));
  Serial.print(static_cast<int>(WiFi.status()));
  Serial.print(F(" RSSI="));
  Serial.print(WiFi.RSSI());
  Serial.print(F(" IP="));
  Serial.print(WiFi.localIP().toString());
  Serial.print(F(" Heap="));
  Serial.print(ESP.getFreeHeap());
  Serial.print(F(" MaxBlock="));
  Serial.print(ESP.getMaxFreeBlockSize());
  Serial.print(F(" Frag="));
  Serial.print(ESP.getHeapFragmentation());
  Serial.println(F("%"));
}

/**
 * Logs a heap lifecycle checkpoint for debugging TLS resource cleanup.
 * Captures heap state at specific stages of an HTTPS request to distinguish
 * temporary TLS allocations from persistent heap fragmentation.
 */
static void logHeapCheckpoint(const char *label, const char *stage) {
  Serial.print(F("[HEAP]["));
  Serial.print(label);
  Serial.print(F("]["));
  Serial.print(stage);
  Serial.print(F("] Heap="));
  Serial.print(ESP.getFreeHeap());
  Serial.print(F(" MaxBlock="));
  Serial.print(ESP.getMaxFreeBlockSize());
  Serial.print(F(" Frag="));
  Serial.print(ESP.getHeapFragmentation());
  Serial.println(F("%"));
}

struct OtaCheckInfo {
  bool available = false;
  long jobId = 0;
  String version;
  String sha256;
  String signatureBase64;
  String downloadUrl;
  String downloadToken;
  String priority;
  String targetDeviceType;
  size_t size = 0;
};

/** Ensures HTTPClient::end() runs on every path after a successful begin(). */
struct OtaHttpGuard {
  explicit OtaHttpGuard(HTTPClient &client) : http(client) {}
  ~OtaHttpGuard() { http.end(); }
  HTTPClient &http;
};

static bool otaKeyWarningPrinted = false;

/** Set while an OTA download/install is in progress to prevent concurrent operations. */
static bool otaInProgress = false;

static bool otaUrlStartsWithConfiguredBase(const String &url) {
  const String base = String(OTA_API_BASE_URL);
  if (!url.startsWith(base)) return false;
  if (url.length() == base.length()) return true;
  const char boundary = url.charAt(base.length());
  return boundary == '/' || boundary == '?';
}

#if OTA_USE_HTTPS
/** Bounded NTP sync; required before BearSSL validates certificate dates. */
static bool otaEnsureTime(unsigned long timeoutMs) {
  Serial.println(F("[OTA][DIAG] NTP sync attempted"));
  configTime(0, 0, "pool.ntp.org", "time.nist.gov");
  unsigned long start = millis();
  while (millis() - start < timeoutMs) {
    time_t now = time(nullptr);
    if (now > 1600000000) { // 2020-09-13, well after current CA validity
      Serial.println(F("[OTA][DIAG] Time sync OK"));
      return true;
    }
    delay(250);
  }
  Serial.println(F("[OTA][DIAG] NTP sync timed out; HTTPS update check skipped"));
  return false;
}

/** Configures strict certificate validation. Hostname is checked by BearSSL on connect. */
static void otaConfigureSecureClient(WiFiClientSecure &client) {
  static BearSSL::X509List trustAnchor(OTA_TLS_ROOT_CA_PEM);
  client.setTrustAnchors(&trustAnchor);
  client.setTimeout(15000);
}
#else
static bool otaEnsureTime(unsigned long) {
  // Plain HTTP local-LAN testing does not use TLS certificate validation.
  Serial.println(F("[OTA][DIAG] Time sync skipped (plain HTTP local build)"));
  return true;
}
#endif

static void otaAddAuthHeaders(HTTPClient &http, bool useDeviceKey,
                              const String &deviceKey, const char *bootstrapKey) {
  if (useDeviceKey && deviceKey.length() > 0) {
    http.addHeader(OTA_HEADER_DEVICE_KEY, deviceKey);
  } else {
    http.addHeader(OTA_HEADER_BOOTSTRAP_KEY, bootstrapKey);
  }
}

static bool otaBeginHttp(HTTPClient &http, WiFiClient &client, const String &url) {
#if OTA_USE_HTTPS
  otaConfigureSecureClient(static_cast<WiFiClientSecure &>(client));
#endif
  return http.begin(client, url);
}

/**
 * Requests a short-lived session token from the backend over HTTPS.
 *
 * The session token enables subsequent HTTP config polling without transmitting
 * permanent device keys or the bootstrap secret. When authenticated via bootstrap
 * key, the backend also rotates and returns a new device key.
 *
 * @param deviceId          the ESP device ID
 * @param useDeviceKey      true to authenticate with X-ESP-Device-Key, false for bootstrap
 * @param deviceKey         the device key (used when useDeviceKey is true)
 * @param bootstrapKey      the bootstrap key (used when useDeviceKey is false)
 * @param sessionTokenOut   receives the issued session token
 * @param expiryMsOut       receives the token TTL in milliseconds
 * @param newDeviceKeyOut   receives a new device key (only when bootstrap auth was used)
 * @return true on success, false on transport or authentication failure
 */
static bool otaRequestSessionToken(const String &deviceId, bool useDeviceKey,
                                   const String &deviceKey, const char *bootstrapKey,
                                   String &sessionTokenOut, unsigned long &expiryMsOut,
                                   String &newDeviceKeyOut) {
  if (WiFi.status() != WL_CONNECTED) {
    Serial.println(F("[OTA][DIAG] Session token request skipped: Wi-Fi not connected"));
    return false;
  }

#if OTA_USE_HTTPS
  // Time sync is required before BearSSL validates certificate dates.
  if (!otaEnsureTime(10000UL)) {
    Serial.println(F("[OTA] Session token request skipped: time not ready"));
    return false;
  }

  logHeapCheckpoint("ota-session-token", "before-client");
  WiFiClientSecure client;
  otaConfigureSecureClient(client);
  logHeapCheckpoint("ota-session-token", "after-config");
#else
  WiFiClient client;
#endif
  HTTPClient http;
  http.setTimeout(OTA_HTTP_TIMEOUT_MS);

  String url = String(OTA_API_BASE_URL) + F("/api/esp/ota/") + deviceId + F("/session-token");
  Serial.print(F("[OTA][DIAG] Session token URL: "));
  Serial.println(url);
  logNetworkDiagnostics("ota-session-token-begin");
  logHeapCheckpoint("ota-session-token", "before-begin");
  if (!otaBeginHttp(http, client, url)) {
    Serial.println(F("[OTA] Session token request failed: HTTPClient begin failed"));
    logHeapCheckpoint("ota-session-token", "after-begin-failed");
    logNetworkDiagnostics("ota-session-token-begin-failed");
    return false;
  }
  logHeapCheckpoint("ota-session-token", "after-begin");
  OtaHttpGuard guard(http);
  otaAddAuthHeaders(http, useDeviceKey, deviceKey, bootstrapKey);
  http.addHeader(F("Content-Type"), F("application/json"));

  // Empty POST body; the endpoint only needs auth headers and the deviceId path variable.
  unsigned long requestStart = millis();
  int code = http.POST(String(""));
  unsigned long requestDuration = millis() - requestStart;
  Serial.print(F("[OTA] Session token POST duration ms="));
  Serial.println(requestDuration);
  logHeapCheckpoint("ota-session-token", "after-post");

  if (code != 200) {
    Serial.print(F("[OTA] Session token request failed, HTTP "));
    Serial.println(code);
    logNetworkDiagnostics("ota-session-token-non200");
    return false;
  }

  logNetworkDiagnostics("ota-session-token-success");
  String payload = http.getString();
  StaticJsonDocument<512> doc;
  DeserializationError err = deserializeJson(doc, payload);
  if (err) {
    Serial.print(F("[OTA] Session token response parse failed: "));
    Serial.println(err.c_str());
    return false;
  }
  if (!(doc["success"] | false)) {
    Serial.println(F("[OTA] Session token request rejected: success=false"));
    return false;
  }
  JsonObject data = doc["data"];
  if (data.isNull()) {
    Serial.println(F("[OTA] Session token response missing data object"));
    return false;
  }

  const char *token = data["token"];
  if (token == nullptr || strlen(token) == 0) {
    Serial.println(F("[OTA] Session token missing in response"));
    return false;
  }
  sessionTokenOut = token;

  long expiresInMs = data["expiresInMs"] | 0;
  if (expiresInMs <= 0) expiresInMs = SESSION_TOKEN_TTL_MS;
  expiryMsOut = static_cast<unsigned long>(expiresInMs);

  const char *newKey = data["deviceKey"];
  if (newKey != nullptr && strlen(newKey) > 0) {
    newDeviceKeyOut = newKey;
  }

  Serial.println(F("[OTA] Session token obtained successfully"));
  logHeapCheckpoint("ota-session-token", "complete");
  return true;
}

static void otaAbortUpdate() {
  // End() without evenIfRemaining clears any in-progress flash write and the
  // Updater's internal state. It is safe after an error and does not stage a boot.
  if (Update.isRunning()) {
    Update.end(false);
  }
}

static bool otaFetchCheck(const String &deviceId, bool useDeviceKey,
                          const String &deviceKey, const char *bootstrapKey,
                          OtaCheckInfo &info) {
  if (WiFi.status() != WL_CONNECTED) {
    Serial.println(F("[OTA][DIAG] OTA check skipped: Wi-Fi not connected"));
    return false;
  }

#if OTA_USE_HTTPS
  logHeapCheckpoint("ota-check", "before-client");
  WiFiClientSecure client;
  otaConfigureSecureClient(client);
  logHeapCheckpoint("ota-check", "after-config");
#else
  WiFiClient client;
#endif
  HTTPClient http;
  http.setTimeout(OTA_HTTP_TIMEOUT_MS);

  String url = String(OTA_API_BASE_URL) + F("/api/esp/ota/") + deviceId + F("/check");
  Serial.print(F("[OTA][DIAG] OTA check URL: "));
  Serial.println(url);
  logNetworkDiagnostics("ota-check-begin");
  logHeapCheckpoint("ota-check", "before-begin");
  if (!otaBeginHttp(http, client, url)) {
    Serial.println(F("[OTA][DIAG] OTA check failed: HTTPClient begin failed (connection not established)"));
    logHeapCheckpoint("ota-check", "after-begin-failed");
    logNetworkDiagnostics("ota-check-begin-failed");
    return false;
  }
  logHeapCheckpoint("ota-check", "after-begin");
  OtaHttpGuard guard(http);
  otaAddAuthHeaders(http, useDeviceKey, deviceKey, bootstrapKey);
  Serial.println(F("[OTA][DIAG] OTA check request started (GET sending)"));
  logNetworkDiagnostics("ota-check-pre-get");
  logHeapCheckpoint("ota-check", "before-get");

  unsigned long preGetBootMs = millis();
  Serial.print(F("[OTA][DIAG] Pre-GET: bootMs="));
  Serial.print(preGetBootMs);
  Serial.print(F(" RSSI="));
  Serial.print(WiFi.RSSI());
  Serial.print(F(" freeHeap="));
  Serial.print(ESP.getFreeHeap());
  Serial.print(F(" maxBlock="));
  Serial.print(ESP.getMaxFreeBlockSize());
  Serial.print(F(" frag="));
  Serial.print(ESP.getHeapFragmentation());
  Serial.println(F("%"));

  Serial.print(F("[OTA][DIAG] Pre-GET heap: free="));
  Serial.print(ESP.getFreeHeap());
  Serial.print(F(" maxBlock="));
  Serial.println(ESP.getMaxFreeBlockSize());

  unsigned long requestStart = millis();
  int code = http.GET();
  unsigned long requestDuration = millis() - requestStart;

  Serial.print(F("[OTA][DIAG] Post-GET: code="));
  Serial.print(code);
  Serial.print(F(" durationMs="));
  Serial.println(requestDuration);
  Serial.print(F(" freeHeap="));
  Serial.print(ESP.getFreeHeap());
  Serial.print(F(" maxBlock="));
  Serial.print(ESP.getMaxFreeBlockSize());
  Serial.print(F(" frag="));
  Serial.print(ESP.getHeapFragmentation());
  Serial.println(F("%"));

  Serial.print(F("[OTA][DIAG] Post-GET heap: free="));
  Serial.print(ESP.getFreeHeap());
  Serial.print(F(" maxBlock="));
  Serial.println(ESP.getMaxFreeBlockSize());
  Serial.print(F("[OTA][DIAG] OTA check GET duration ms="));
  Serial.println(requestDuration);
  logHeapCheckpoint("ota-check", "after-get");

  if (code < 0) {
    Serial.print(F("[OTA][DIAG] OTA check failed: connection error, HTTPClient code "));
    Serial.println(code);
    Serial.print(F("[OTA][DIAG] HTTPClient error: "));
    Serial.println(HTTPClient::errorToString(code));
    logNetworkDiagnostics("ota-check-failed");
#if OTA_USE_HTTPS
    char tlsError[160] = {0};
    int tlsCode = client.getLastSSLError(tlsError, sizeof(tlsError));
    Serial.print(F("[OTA][DIAG] BearSSL error: code="));
    Serial.print(tlsCode);
    Serial.print(F(" msg="));
    Serial.println(tlsError);
#endif
    return false;
  }
  if (code != 200) {
    Serial.print(F("[OTA][DIAG] OTA check failed, HTTP "));
    Serial.println(code);
    Serial.print(F("[OTA][DIAG] HTTPClient error: "));
    Serial.println(HTTPClient::errorToString(code));
    logNetworkDiagnostics("ota-check-non200");
    return false;
  }
  logNetworkDiagnostics("ota-check-success");
  Serial.println(F("[OTA][DIAG] OTA check HTTP 200 OK"));

  String payload = http.getString();
  StaticJsonDocument<2048> doc;
  DeserializationError err = deserializeJson(doc, payload);
  if (err) {
    Serial.print(F("[OTA][DIAG] OTA check rejected: invalid JSON ("));
    Serial.print(err.c_str());
    Serial.println(F(")"));
    return false;
  }
  if (!(doc["success"] | false)) {
    Serial.println(F("[OTA][DIAG] OTA check rejected: success=false"));
    return false;
  }
  JsonObject data = doc["data"];
  if (data.isNull()) {
    Serial.println(F("[OTA][DIAG] OTA check rejected: response missing data object"));
    return false;
  }
  if (!(data["updateAvailable"] | false)) {
    Serial.println(F("[OTA][DIAG] Backend reports no update available (updateAvailable=false)"));
    return false;
  }
  Serial.print(F("[OTA][DIAG] Backend reports update available: true (version="));
  Serial.print(data["version"].as<String>());
  Serial.print(F(", jobId="));
  Serial.print(data["jobId"] | 0);
  Serial.println(F(")"));

  info.available = true;
  info.jobId = data["jobId"] | 0;
  info.version = data["version"].as<String>();
  info.sha256 = data["sha256"].as<String>();
  info.signatureBase64 = data["signature"].as<String>();
  info.size = data["size"] | 0;
  info.downloadUrl = data["downloadUrl"].as<String>();
  info.downloadToken = data["downloadToken"].as<String>();
  info.priority = data["priority"].as<String>();
  info.targetDeviceType = data["targetDeviceType"].as<String>();

  String missingFields;
  if (info.jobId <= 0) missingFields += F("jobId ");
  if (info.version.length() == 0) missingFields += F("version ");
  if (info.sha256.length() != 64) missingFields += F("sha256 ");
  if (info.signatureBase64.length() == 0) missingFields += F("signature ");
  if (info.size == 0) missingFields += F("size ");
  if (info.downloadUrl.length() == 0) missingFields += F("downloadUrl ");
  if (info.downloadToken.length() == 0) missingFields += F("downloadToken ");
  if (missingFields.length() > 0) {
    Serial.print(F("[OTA][DIAG] Incomplete update metadata; ignoring update (missing/invalid: "));
    Serial.print(missingFields);
    Serial.println(F(")"));
    info.available = false;
    return false;
  }
  if (!otaUrlStartsWithConfiguredBase(info.downloadUrl)) {
    Serial.println(F("[OTA][DIAG] Update ignored: download URL origin is not trusted"));
    info.available = false;
    return false;
  }
  return true;
}

static bool otaReportStatus(const String &deviceId, bool useDeviceKey,
                            const String &deviceKey, const char *bootstrapKey,
                            long jobId, const char *status,
                            const char *installedVersion, const char *failureReason) {
#if OTA_USE_HTTPS
  logHeapCheckpoint("ota-status-report", "before-client");
  WiFiClientSecure client;
  otaConfigureSecureClient(client);
  logHeapCheckpoint("ota-status-report", "after-config");
#else
  WiFiClient client;
#endif
  HTTPClient http;
  http.setTimeout(OTA_HTTP_TIMEOUT_MS);

  String url = String(OTA_API_BASE_URL) + F("/api/esp/ota/") + deviceId + F("/status");
  logNetworkDiagnostics("ota-status-report-begin");
  logHeapCheckpoint("ota-status-report", "before-begin");
  if (!otaBeginHttp(http, client, url)) return false;
  logHeapCheckpoint("ota-status-report", "after-begin");
  OtaHttpGuard guard(http);
  otaAddAuthHeaders(http, useDeviceKey, deviceKey, bootstrapKey);
  http.addHeader(F("Content-Type"), F("application/json"));

  StaticJsonDocument<256> doc;
  doc["jobId"] = jobId;
  doc["status"] = status;
  if (installedVersion != nullptr && installedVersion[0] != '\0') {
    doc["installedVersion"] = installedVersion;
  }
  if (failureReason != nullptr && failureReason[0] != '\0') {
    String reason(failureReason);
    if (reason.length() > 120) reason = reason.substring(0, 120);
    doc["failureReason"] = reason;
  }
  String body;
  serializeJson(doc, body);

  logNetworkDiagnostics("ota-status-report-pre-post");
  logHeapCheckpoint("ota-status-report", "before-post");

  unsigned long requestStart = millis();
  int code = http.POST(body);
  unsigned long requestDuration = millis() - requestStart;
  Serial.print(F("[OTA] Status report (job="));
  Serial.print(jobId);
  Serial.print(F(" status="));
  Serial.print(status);
  Serial.print(F("): HTTP "));
  Serial.print(code);
  Serial.print(F(" duration ms="));
  Serial.println(requestDuration);
  logHeapCheckpoint("ota-status-report", "after-post");
  logNetworkDiagnostics("ota-status-report-complete");
  return code == 200;
}

static void otaReportFailure(const String &deviceId, bool useDeviceKey,
                             const String &deviceKey, const char *bootstrapKey,
                             long jobId, const char *failureReason) {
  // The caller must close the download HTTP connection first so the ESP8266
  // Wi-Fi stack is not left with two sockets/clients. Abort any in-progress
  // update, then report failure over a fresh connection.
  otaAbortUpdate();
  ESP.wdtFeed();
  otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                  jobId, "FAILED", nullptr, failureReason);
}

/**
 * Reports the currently running firmware version to the backend via
 * POST /api/esp/ota/{deviceId}/version. Idempotent: safe to call repeatedly;
 * the backend stores only the latest reported version.
 * Returns true on HTTP 200, false on transport or server error.
 */
static bool otaReportVersion(const String &deviceId, bool useDeviceKey,
                             const String &deviceKey, const char *bootstrapKey,
                             const char *firmwareVersion) {
  if (firmwareVersion == nullptr || firmwareVersion[0] == '\0') {
    Serial.println(F("[OTA] Version report skipped: empty firmware version"));
    return false;
  }
#if OTA_USE_HTTPS
  logHeapCheckpoint("ota-version-report", "before-client");
  WiFiClientSecure client;
  otaConfigureSecureClient(client);
  logHeapCheckpoint("ota-version-report", "after-config");
#else
  WiFiClient client;
#endif
  HTTPClient http;
  http.setTimeout(OTA_HTTP_TIMEOUT_MS);

  String url = String(OTA_API_BASE_URL) + F("/api/esp/ota/") + deviceId + F("/version");
  logNetworkDiagnostics("ota-version-report-begin");
  logHeapCheckpoint("ota-version-report", "before-begin");
  if (!otaBeginHttp(http, client, url)) {
    Serial.println(F("[OTA] Version report failed: HTTPClient begin failed"));
    logHeapCheckpoint("ota-version-report", "after-begin-failed");
    logNetworkDiagnostics("ota-version-report-begin-failed");
    return false;
  }
  logHeapCheckpoint("ota-version-report", "after-begin");
  OtaHttpGuard guard(http);
  otaAddAuthHeaders(http, useDeviceKey, deviceKey, bootstrapKey);
  http.addHeader(F("Content-Type"), F("application/json"));

  StaticJsonDocument<128> doc;
  doc["installedVersion"] = firmwareVersion;
  String body;
  serializeJson(doc, body);

  logNetworkDiagnostics("ota-version-report-pre-post");
  logHeapCheckpoint("ota-version-report", "before-post");

  unsigned long requestStart = millis();
  int code = http.POST(body);
  unsigned long requestDuration = millis() - requestStart;
  Serial.print(F("[OTA] Version report ("));
  Serial.print(firmwareVersion);
  Serial.print(F("): HTTP "));
  Serial.print(code);
  Serial.print(F(" duration ms="));
  Serial.println(requestDuration);
  logHeapCheckpoint("ota-version-report", "after-post");
  logNetworkDiagnostics("ota-version-report-complete");
  return code == 200;
}

static int otaBase64Decode(const String &input, uint8_t *output, size_t outputSize) {
  static const char *alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  uint32_t accumulator = 0;
  int bits = 0;
  size_t written = 0;
  for (unsigned int i = 0; i < input.length(); i++) {
    char c = input.charAt(i);
    if (c == '=') break;
    if (c == '\r' || c == '\n' || c == ' ' || c == '\t') continue;
    const char *pos = strchr(alphabet, c);
    if (pos == nullptr) return -1;
    accumulator = (accumulator << 6) | static_cast<uint32_t>(pos - alphabet);
    bits += 6;
    if (bits >= 8) {
      bits -= 8;
      if (written >= outputSize) return -1;
      output[written++] = static_cast<uint8_t>((accumulator >> bits) & 0xff);
    }
  }
  return static_cast<int>(written);
}

static bool otaSha256DigestEquals(const uint8_t digest[32], const String &expectedHex) {
  if (expectedHex.length() != 64) return false;
  char actual[65];
  static const char hex[] = "0123456789abcdef";
  for (size_t i = 0; i < 32; i++) {
    actual[i * 2] = hex[(digest[i] >> 4) & 0x0f];
    actual[i * 2 + 1] = hex[digest[i] & 0x0f];
  }
  actual[64] = '\0';
  return strcasecmp(actual, expectedHex.c_str()) == 0;
}

static bool otaInstallFirmware(const OtaCheckInfo &info, const String &deviceId,
                               bool useDeviceKey, const String &deviceKey,
                               const char *bootstrapKey) {
  static BearSSL::PublicKey publicKey(OTA_SIGNING_PUBLIC_KEY);
  if (!publicKey.isRSA()) {
    otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                    info.jobId, "FAILED", nullptr, "OTA public key is missing or invalid");
    return false;
  }

  static BearSSL::HashSHA256 hash;
  static BearSSL::SigningVerifier verifier(&publicKey);
  Update.installSignature(&hash, &verifier);

  const uint32_t signatureLength = verifier.length();
  if (signatureLength == 0 || signatureLength > OTA_SIGNATURE_MAX_BYTES) {
    otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                    info.jobId, "FAILED", nullptr, "Unsupported OTA signature key");
    return false;
  }

  uint8_t signature[OTA_SIGNATURE_MAX_BYTES];
  int decodedLength = otaBase64Decode(info.signatureBase64, signature, sizeof(signature));
  if (decodedLength < 0 || static_cast<uint32_t>(decodedLength) != signatureLength) {
    otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                    info.jobId, "FAILED", nullptr, "Invalid OTA signature encoding");
    return false;
  }

  if (info.size > OTA_MAX_FIRMWARE_SIZE) {
    otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                    info.jobId, "FAILED", nullptr, "Firmware exceeds device size limit");
    return false;
  }
  size_t totalSize = info.size + signatureLength + sizeof(uint32_t);
  if (totalSize > ESP.getFreeSketchSpace()) {
    otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                    info.jobId, "FAILED", nullptr, "Not enough flash space for update");
    return false;
  }

  // The token is scoped to this job and expires quickly; it is never stored.
  String downloadUrl = info.downloadUrl;
  downloadUrl += (downloadUrl.indexOf('?') >= 0 ? "&token=" : "?token=");
  downloadUrl += info.downloadToken;
  if (!otaUrlStartsWithConfiguredBase(downloadUrl)) {
    otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                    info.jobId, "FAILED", nullptr, "Download URL is not trusted");
    return false;
  }

  otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                  info.jobId, "DOWNLOADING", nullptr, nullptr);

  bool updateStarted = false;
  bool updateEndOk = false;
  String downloadError;

#if OTA_USE_HTTPS
  logHeapCheckpoint("ota-download", "before-client");
  WiFiClientSecure client;
  otaConfigureSecureClient(client);
  logHeapCheckpoint("ota-download", "after-config");
#else
  WiFiClient client;
#endif
  HTTPClient http;
  http.setTimeout(OTA_HTTP_TIMEOUT_MS);

  if (!otaBeginHttp(http, client, downloadUrl)) {
    downloadError = "Could not start firmware download";
    logHeapCheckpoint("ota-download", "after-begin-failed");
    logNetworkDiagnostics("ota-download-begin-failed");
  } else {
    logHeapCheckpoint("ota-download", "after-begin");
    logNetworkDiagnostics("ota-download-begin");
    otaAddAuthHeaders(http, useDeviceKey, deviceKey, bootstrapKey);

    logNetworkDiagnostics("ota-download-pre-get");
    logHeapCheckpoint("ota-download", "before-get");

    unsigned long requestStart = millis();
    int code = http.GET();
    unsigned long requestDuration = millis() - requestStart;
    Serial.print(F("[OTA] Download GET duration ms="));
    Serial.println(requestDuration);
    logHeapCheckpoint("ota-download", "after-get");

    if (code != 200) {
      downloadError = "Firmware download was rejected";
      logNetworkDiagnostics("ota-download-non200");
    } else {
      long contentLength = http.getSize();
      if (contentLength > 0 && static_cast<size_t>(contentLength) != info.size) {
        downloadError = "Firmware size mismatch";
      } else if (!Update.begin(totalSize, U_FLASH)) {
        downloadError = "Updater could not start";
      } else {
        updateStarted = true;
        WiFiClient *stream = http.getStreamPtr();
        uint8_t buffer[OTA_BUFFER_SIZE];
        br_sha256_context shaContext;
        br_sha256_init(&shaContext);
        uint8_t digest[32];
        size_t written = 0;
        unsigned long started = millis();

        while (written < info.size) {
          if (millis() - started > OTA_HTTP_TIMEOUT_MS) {
            downloadError = "Firmware download timed out";
            break;
          }
          int available = stream->available();
          if (available <= 0) {
            // Avoid a tight busy-loop while the TCP/Wi-Fi stack drains.
            yield();
            delay(1);
            continue;
          }
          size_t chunk = static_cast<size_t>(available);
          if (chunk > sizeof(buffer)) chunk = sizeof(buffer);
          if (chunk > info.size - written) chunk = info.size - written;
          int read = stream->readBytes(buffer, chunk);
          if (read <= 0) {
            yield();
            delay(1);
            continue;
          }
          if (Update.write(buffer, static_cast<size_t>(read)) != static_cast<size_t>(read)) {
            downloadError = Update.getErrorString();
            break;
          }
          br_sha256_update(&shaContext, buffer, static_cast<size_t>(read));
          written += static_cast<size_t>(read);
          ESP.wdtFeed();
          yield();
        }

        if (downloadError.isEmpty() && written == info.size) {
          br_sha256_out(&shaContext, digest);
          if (!otaSha256DigestEquals(digest, info.sha256)) {
            downloadError = "Firmware SHA-256 mismatch";
          }
        }

        // Close the download HTTP connection before opening the status connection.
        http.end();
        logHeapCheckpoint("ota-download", "after-end");
        if (!downloadError.isEmpty()) {
          // No need to keep the update running after a failed download/hash.
          otaAbortUpdate();
          otaReportFailure(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                           info.jobId, downloadError.c_str());
          Serial.print(F("[OTA] "));
          Serial.println(downloadError);
          return false;
        }

        // Now the update is fully written and SHA-256 verified. Close any
        // remaining client state and report INSTALLING before signature end().
        yield();
        otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                        info.jobId, "INSTALLING", nullptr, nullptr);

        uint32_t signatureLengthField = signatureLength;
        if (Update.write(signature, signatureLength) != signatureLength
            || Update.write(reinterpret_cast<uint8_t *>(&signatureLengthField), sizeof(signatureLengthField))
               != sizeof(signatureLengthField)) {
          updateEndOk = false;
          downloadError = Update.getErrorString();
        } else {
          // Verification reads back flash and verifies the RSA signature.
          updateEndOk = Update.end();
          if (!updateEndOk) {
            downloadError = Update.getErrorString();
          }
        }
      }
    }
  }

  if (!updateStarted) {
    // Update never started; just close the download connection and report failure.
    http.end();
    otaReportFailure(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                     info.jobId, downloadError.c_str());
    return false;
  }

  if (!downloadError.isEmpty()) {
    // Ensure any partial update is aborted before reporting failure.
    otaAbortUpdate();
    http.end();
    otaReportFailure(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                     info.jobId, downloadError.c_str());
    Serial.print(F("[OTA] "));
    Serial.println(downloadError);
    return false;
  }

  if (!updateEndOk) {
    otaAbortUpdate();
    http.end();
    otaReportFailure(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                     info.jobId, downloadError.c_str());
    Serial.print(F("[OTA] Update verification failed: "));
    Serial.println(downloadError);
    return false;
  }

  otaReportStatus(deviceId, useDeviceKey, deviceKey, bootstrapKey,
                  info.jobId, "SUCCESS", info.version.c_str(), nullptr);
  Serial.print(F("[OTA] Installed firmware "));
  Serial.println(info.version);
  delay(100);
  ESP.restart();
  return true;
}

/**
 * Runs one OTA discovery cycle. Returns true only when an update was found
 * and safely installed (the device reboots immediately afterward).
 */
static bool otaRunOnce(const String &deviceId, bool useDeviceKey,
                       const String &deviceKey, const char *bootstrapKey,
                       const char *currentVersion) {
  Serial.print(F("[OTA][DIAG] otaRunOnce start (currentVersion="));
  Serial.print(currentVersion);
  Serial.println(F(")"));

  // Prevent concurrent OTA operations (e.g. config poll overlapping OTA check).
  if (otaInProgress) {
    Serial.println(F("[OTA] OTA already in progress; skipping this cycle"));
    return false;
  }

  const bool keyPresent = (OTA_SIGNING_PUBLIC_KEY[0] != '\0');
  Serial.print(F("[OTA][DIAG] Signing public key present: "));
  Serial.println(keyPresent ? F("yes") : F("no"));
  if (!keyPresent) {
    if (!otaKeyWarningPrinted) {
      Serial.println(F("[OTA] Signing public key not embedded; OTA disabled"));
      otaKeyWarningPrinted = true;
    }
    return false;
  }

  const bool timeReady = otaEnsureTime(10000UL);
  Serial.print(F("[OTA][DIAG] Time ready for HTTPS check: "));
  Serial.println(timeReady ? F("yes") : F("no"));
  if (!timeReady) return false;

  OtaCheckInfo info;
  if (!otaFetchCheck(deviceId, useDeviceKey, deviceKey, bootstrapKey, info)) return false;
  if (!info.available) return false;
  // The backend already decided whether an update is needed using semantic
  // version comparison against d_firmware_version. The ESP does not repeat
  // that comparison here; it trusts the backend's APPROVED-job decision.
  if (info.targetDeviceType != String(OTA_TARGET_DEVICE_TYPE)) {
    Serial.print(F("[OTA][DIAG] Update ignored: incompatible target device type (backend='"));
    Serial.print(info.targetDeviceType);
    Serial.print(F("', expected='"));
    Serial.print(OTA_TARGET_DEVICE_TYPE);
    Serial.println(F("')"));
    return false;
  }

  Serial.print(F("[OTA][DIAG] Proceeding to install approved update: "));
  Serial.println(info.version);
  Serial.print(F("[OTA] Approved update found: "));
  Serial.println(info.version);

  otaInProgress = true;
  bool result = otaInstallFirmware(info, deviceId, useDeviceKey, deviceKey, bootstrapKey);
  otaInProgress = false;
  return result;
}

#endif // OTA_UPDATE_H
