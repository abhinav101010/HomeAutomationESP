#ifndef OTA_UPDATE_H
#define OTA_UPDATE_H

// -----------------------------------------------------------------------------
// Simplified automatic OTA helper.
//
// Flow (single endpoint, used for both version reporting and update checking):
//   1. POST /api/esp/ota/{deviceId}/check  body: {"installedVersion": "..."}
//   2. Backend persists the reported version (d_firmware_version) and compares it
//      against the latest active published release.
//   3a. No update: JSON {updateAvailable:false, currentVersion, latestVersion}.
//   3b. Update available: firmware BIN as the body with X-OTA-* verification
//       headers and Content-Type: application/octet-stream.
//   4. ESP downloads the binary stream directly into the ESP8266 Updater,
//      verifies target device type, size, SHA-256 and the RSA signature,
//      then restarts ONLY after Update.end() succeeds.
//
// Production (OTA_USE_HTTPS=1, default): HTTPS with strict TLS validation.
// Local trusted LAN testing (OTA_USE_HTTPS=0): plain HTTP to the local backend.
// SHA-256 and RSA signature verification always run before installation.
//
// No OTA jobs, approvals, download tokens or per-device state. Restart happens
// only on the verified-success install path. Failures never reboot and never
// interrupt relay/config polling.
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

/** Logs network and heap diagnostics for a given label. */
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

/** Logs a heap lifecycle checkpoint. */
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

/** Ensures HTTPClient::end() runs on every path after a successful begin(). */
struct OtaHttpGuard {
  explicit OtaHttpGuard(HTTPClient &client) : http(client) {}
  ~OtaHttpGuard() { http.end(); }
  HTTPClient &http;
};

#if OTA_USE_HTTPS
/**
 * Non-blocking-friendly NTP readiness check for BearSSL cert validation.
 * Configures SNTP once, then polls current epoch. Never blocks relay polling:
 * callers pass timeoutMs=0 for a readiness probe (normal loop path).
 * A timeout/failure is reported but never triggers reboot/reset.
 */
static bool otaEnsureTime(unsigned long timeoutMs) {
  static bool sntpConfigured = false;
  time_t now = time(nullptr);
  if (now > 1600000000) { // 2020-09-13, well after current CA validity
    return true;
  }

  if (WiFi.status() != WL_CONNECTED) {
    Serial.println(F("[OTA][DIAG] NTP sync skipped: Wi-Fi not connected"));
    return false;
  }

  if (!sntpConfigured) {
    // UTC (offset 0). SNTP uses UDP/123 and DNS for the configured pool names.
    configTime(0, 0, "pool.ntp.org", "time.nist.gov", "time.google.com");
    sntpConfigured = true;
    Serial.print(F("[OTA][DIAG] NTP sync started (UTC, UDP/123). epoch="));
    Serial.println(static_cast<long>(now));
  } else {
    Serial.print(F("[OTA][DIAG] NTP sync pending. epoch="));
    Serial.println(static_cast<long>(now));
  }

  unsigned long start = millis();
  do {
    ESP.wdtFeed();
    yield();
    now = time(nullptr);
    if (now > 1600000000) {
      Serial.print(F("[OTA][DIAG] Time sync OK. epoch="));
      Serial.println(static_cast<long>(now));
      return true;
    }
    if (timeoutMs == 0 || (millis() - start) >= timeoutMs) {
      break;
    }
    delay(250);
  } while ((millis() - start) < timeoutMs);

  if (timeoutMs == 0) {
    Serial.println(F("[OTA][DIAG] Time not synced yet; will retry without blocking"));
  } else {
    Serial.print(F("[OTA][DIAG] NTP sync timed out after ms="));
    Serial.print(timeoutMs);
    Serial.print(F(" epoch="));
    Serial.println(static_cast<long>(now));
  }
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
  http.setFollowRedirects(HTTPC_DISABLE_FOLLOW_REDIRECTS);
  return http.begin(client, url);
}

static void otaAbortUpdate() {
  // End() without evenIfRemaining clears any in-progress flash write and the
  // Updater's internal state. Safe after an error; does not stage a boot.
  if (Update.isRunning()) {
    Update.end(false);
  }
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

/**
 * Installs a firmware binary streamed directly from the OTA check response.
 *
 * Called only when the backend signaled an update via a binary body.
 * Verifies: target device type, size, SHA-256 (computed while streaming) and
 * the RSA signature (via Update.installSignature + Update.end).
 *
 * Restarts the device ONLY after Update.end() succeeds. On any failure it
 * aborts, logs, and returns false without rebooting.
 */
static bool otaInstallFromStream(HTTPClient &http, const String &deviceId,
                                 bool useDeviceKey, const String &deviceKey, const char *bootstrapKey,
                                 const String &version, const String &filename, size_t size,
                                 const String &sha256, const String &signatureB64,
                                 const String &targetDeviceType) {
  (void)deviceId; (void)useDeviceKey; (void)deviceKey; (void)bootstrapKey;
  (void)filename;

  // 1. Target device type must be ESP8266.
  if (!targetDeviceType.equalsIgnoreCase(OTA_TARGET_DEVICE_TYPE)) {
    Serial.print(F("[OTA] Rejected: incompatible target device type ('"));
    Serial.print(targetDeviceType);
    Serial.print(F("', expected '"));
    Serial.print(OTA_TARGET_DEVICE_TYPE);
    Serial.println(F("')"));
    return false;
  }

  // 2. Firmware size validation.
  if (size == 0 || size > OTA_MAX_FIRMWARE_SIZE) {
    Serial.print(F("[OTA] Rejected: invalid firmware size="));
    Serial.println(size);
    return false;
  }

  // 3. RSA signature setup using the embedded public key.
  BearSSL::PublicKey publicKey(OTA_SIGNING_PUBLIC_KEY);
  if (!publicKey.isRSA()) {
    Serial.println(F("[OTA] Rejected: OTA public key missing or invalid"));
    return false;
  }
  BearSSL::HashSHA256 hash;
  BearSSL::SigningVerifier verifier(&publicKey);
  Update.installSignature(&hash, &verifier);
  uint32_t sigLen = verifier.length();
  if (sigLen == 0 || sigLen > OTA_SIGNATURE_MAX_BYTES) {
    Serial.print(F("[OTA] Rejected: unsupported signature length="));
    Serial.println(sigLen);
    return false;
  }

  uint8_t signature[OTA_SIGNATURE_MAX_BYTES];
  int decoded = otaBase64Decode(signatureB64, signature, sizeof(signature));
  if (decoded < 0 || (uint32_t)decoded != sigLen) {
    Serial.println(F("[OTA] Rejected: invalid signature encoding"));
    return false;
  }

  size_t totalSize = size + sigLen + sizeof(uint32_t);
  if (totalSize > ESP.getFreeSketchSpace()) {
    Serial.print(F("[OTA] Rejected: not enough flash space (need="));
    Serial.print(totalSize);
    Serial.print(F(" available="));
    Serial.print(ESP.getFreeSketchSpace());
    Serial.println(F(")"));
    return false;
  }

  Serial.print(F("[OTA] Installing firmware "));
  Serial.print(version);
  Serial.print(F(" size="));
  Serial.println(size);

  // 4. Begin the flash update.
  if (!Update.begin(totalSize, U_FLASH)) {
    Serial.println(F("[OTA] Rejected: Updater could not start"));
    return false;
  }

  // 5. Stream the firmware into the updater while computing SHA-256.
  WiFiClient *stream = http.getStreamPtr();
  br_sha256_context shaCtx;
  br_sha256_init(&shaCtx);
  uint8_t buffer[OTA_BUFFER_SIZE];
  size_t written = 0;
  unsigned long started = millis();

  while (written < size) {
    if (millis() - started > OTA_HTTP_TIMEOUT_MS) {
      Serial.println(F("[OTA] Download timed out"));
      otaAbortUpdate();
      return false;
    }
    int available = stream->available();
    if (available <= 0) {
      // Avoid a tight busy-loop while the TCP/Wi-Fi stack drains.
      yield();
      delay(1);
      continue;
    }
    size_t chunk = (size_t)available;
    if (chunk > sizeof(buffer)) chunk = sizeof(buffer);
    if (chunk > size - written) chunk = size - written;
    size_t read = stream->readBytes((char *)buffer, chunk);
    if (read == 0) {
      yield();
      delay(1);
      continue;
    }
    if (Update.write(buffer, read) != read) {
      Serial.println(F("[OTA] Rejected: flash write failed"));
      otaAbortUpdate();
      return false;
    }
    br_sha256_update(&shaCtx, buffer, read);
    written += read;
    ESP.wdtFeed();
    yield();
  }

  // 6. SHA-256 verification against the backend-provided digest.
  uint8_t digest[32];
  br_sha256_out(&shaCtx, digest);
  if (!otaSha256DigestEquals(digest, sha256)) {
    Serial.println(F("[OTA] Rejected: SHA-256 mismatch"));
    otaAbortUpdate();
    return false;
  }

  // 7. Append signature + length field, then finalize (verifies RSA signature).
  uint32_t sigLenField = sigLen;
  if (Update.write(signature, sigLen) != sigLen
      || Update.write(reinterpret_cast<uint8_t *>(&sigLenField), sizeof(sigLenField))
             != sizeof(sigLenField)) {
    Serial.println(F("[OTA] Rejected: signature write failed"));
    otaAbortUpdate();
    return false;
  }

  bool endOk = Update.end();
  if (!endOk) {
    Serial.println(F("[OTA] Rejected: signature verification failed"));
    otaAbortUpdate();
    return false;
  }

  // 8. Success: restart only after a verified installation.
  Serial.print(F("[OTA] Installed firmware "));
  Serial.println(version);
  Serial.println(F("[OTA] Restarting to boot new firmware"));
  ESP.wdtFeed();
  yield();
  delay(250); // allow serial/TCP buffers to flush before reboot
  ESP.restart();
  delay(100);
  return true;
}

/**
 * Single OTA check endpoint used for both version reporting and update checking.
 *
 * POSTs the currently installed firmware version to the backend. The backend
 * persists d_firmware_version and replies either:
 *   - JSON (updateAvailable=false) when up to date, or
 *   - the firmware binary (Content-Type: application/octet-stream) when an
 *     update is available.
 *
 * Returns true when the check completed (update or not). Returns false on
 * transport/HTTP failure; the caller retries at the next scheduled interval.
 * Never reboots on failure.
 */
static bool otaCheckAndUpdate(const String &deviceId, bool useDeviceKey,
                              const String &deviceKey, const char *bootstrapKey,
                              const char *currentVersion) {
  if (WiFi.status() != WL_CONNECTED) {
    Serial.println(F("[OTA] Check skipped: Wi-Fi not connected"));
    return false;
  }
  if (ESP.getMaxFreeBlockSize() < 12000) {
    Serial.print(F("[OTA] Check skipped: low max free block="));
    Serial.println(ESP.getMaxFreeBlockSize());
    return false;
  }

  // Non-blocking NTP readiness; defer if not synced yet (retry next cycle).
  if (!otaEnsureTime(0)) {
    Serial.println(F("[OTA] Check deferred: time not synced yet"));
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
  http.setFollowRedirects(HTTPC_DISABLE_FOLLOW_REDIRECTS);

  String url = String(OTA_API_BASE_URL) + F("/api/esp/ota/") + deviceId + F("/check");
  Serial.print(F("[OTA] Check URL: "));
  Serial.println(url);
  logNetworkDiagnostics("ota-check-begin");
  logHeapCheckpoint("ota-check", "before-begin");
  if (!otaBeginHttp(http, client, url)) {
    Serial.println(F("[OTA] Check failed: HTTPClient begin failed"));
    logHeapCheckpoint("ota-check", "after-begin-failed");
    return false;
  }
  logHeapCheckpoint("ota-check", "after-begin");

  const char *headerKeys[] = {
    "Content-Type",
    "X-OTA-Update-Available",
    "X-OTA-Version",
    "X-OTA-Filename",
    "X-OTA-Size",
    "X-OTA-SHA256",
    "X-OTA-Signature",
    "X-OTA-Target-Device-Type"
  };
  http.collectHeaders(headerKeys, sizeof(headerKeys) / sizeof(headerKeys[0]));

  OtaHttpGuard guard(http);
  otaAddAuthHeaders(http, useDeviceKey, deviceKey, bootstrapKey);
  http.addHeader(F("Content-Type"), F("application/json"));

  StaticJsonDocument<128> req;
  req["installedVersion"] = currentVersion;
  String body;
  serializeJson(req, body);

  ESP.wdtFeed();
  yield();
  unsigned long requestStart = millis();
  int code = http.POST(body);
  unsigned long requestDuration = millis() - requestStart;
  ESP.wdtFeed();
  yield();

  Serial.print(F("[OTA] Check: HTTP "));
  Serial.print(code);
  Serial.print(F(" duration ms="));
  Serial.println(requestDuration);
  logHeapCheckpoint("ota-check", "after-post");
  logNetworkDiagnostics("ota-check-complete");

  if (code < 0) {
    Serial.print(F("[OTA] Check failed: connection error, HTTPClient code "));
    Serial.println(code);
    Serial.print(F("[OTA] HTTPClient error: "));
    Serial.println(HTTPClient::errorToString(code));
#if OTA_USE_HTTPS
    char tlsError[160] = {0};
    int tlsCode = client.getLastSSLError(tlsError, sizeof(tlsError));
    Serial.print(F("[OTA] BearSSL error: code="));
    Serial.print(tlsCode);
    Serial.print(F(" msg="));
    Serial.println(tlsError);
#endif
    return false;
  }
  if (code != 200) {
    Serial.print(F("[OTA] Check failed, HTTP "));
    Serial.println(code);
    return false;
  }

  String contentType = http.header("Content-Type");
  bool isBinary = contentType.indexOf(F("application/octet-stream")) >= 0;

  if (isBinary) {
    String version = http.header("X-OTA-Version");
    String filename = http.header("X-OTA-Filename");
    String sizeStr = http.header("X-OTA-Size");
    String sha256 = http.header("X-OTA-SHA256");
    String signature = http.header("X-OTA-Signature");
    String targetDeviceType = http.header("X-OTA-Target-Device-Type");

    Serial.print(F("[OTA] Update available: "));
    Serial.println(version);
    Serial.print(F("[OTA] Filename: "));
    Serial.println(filename);
    Serial.print(F("[OTA] Size: "));
    Serial.println(sizeStr);
    Serial.print(F("[OTA] SHA-256: "));
    Serial.println(sha256);
    Serial.print(F("[OTA] Target: "));
    Serial.println(targetDeviceType);

    size_t size = 0;
    if (sizeStr.length() > 0) {
      size = (size_t)strtoul(sizeStr.c_str(), nullptr, 10);
    }

    return otaInstallFromStream(http, deviceId, useDeviceKey, deviceKey, bootstrapKey,
                                version, filename, size, sha256, signature, targetDeviceType);
  }

  // JSON response: up to date (or an unexpected JSON payload).
  Serial.println(F("[OTA] Check response: JSON payload"));
  String payload = http.getString();
  ESP.wdtFeed();
  yield();
  StaticJsonDocument<512> resp;
  DeserializationError err = deserializeJson(resp, payload);
  if (err) {
    Serial.print(F("[OTA] Check rejected: invalid JSON ("));
    Serial.print(err.c_str());
    Serial.println(F(")"));
    return false;
  }
  bool updateAvailable = resp["updateAvailable"] | false;
  String cur = resp["currentVersion"] | "";
  String latest = resp["latestVersion"] | "";
  Serial.print(F("[OTA] Update available: "));
  Serial.println(updateAvailable ? F("yes") : F("no"));
  Serial.print(F("[OTA] Current version: "));
  Serial.println(cur);
  Serial.print(F("[OTA] Latest version: "));
  Serial.println(latest);
  if (updateAvailable) {
    Serial.println(F("[OTA] Warning: JSON reported update available but no binary body; ignoring"));
  }
  return true;
}

#endif // OTA_UPDATE_H
