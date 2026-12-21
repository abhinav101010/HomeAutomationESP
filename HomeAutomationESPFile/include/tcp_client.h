#ifndef TCP_CLIENT_H
#define TCP_CLIENT_H

#include "tcp_config.h"
#include <ArduinoJson.h>
#include <ESP8266WiFi.h>
#include <WiFiClientSecure.h>
#include <time.h>

struct TcpRelayCommand {
  bool hasCommand = false;
  int relay = 0; // 1-4
  bool on = false;
  String commandId;
  String messageId;
};

class EspTcpClient {
public:
  void begin(const String &deviceId, const String &deviceKey) {
    _deviceId = deviceId;
    _deviceKey = deviceKey;
  }

  void setDeviceKey(const String &deviceKey) { _deviceKey = deviceKey; }

  bool isAuthenticated() const { return _connected && _authenticated; }

  void loop(bool wifiConnected) {
    if (!wifiConnected) {
      _resetConnection();
      return;
    }
    if (_deviceKey.length() == 0)
      return; // wait for provisioned key

    const unsigned long now = millis();
    if (!_connected) {
      if (now - _lastConnectAttemptMs < _reconnectDelayMs)
        return;
      _lastConnectAttemptMs = now;
      _attemptConnect();
      return;
    }

    if (!_client->connected()) {
      Serial.println(F("[TCP] Connection lost"));
      _resetConnection();
      _scheduleReconnect();
      return;
    }

    _readIncoming();

    if (_connected && !_authenticated) {
      // wait for AUTH_ACK, timeout handled by server; also reconnect if too
      // long
      if (now - _connectStartedMs > TCP_CONNECT_TIMEOUT_MS + 5000) {
        Serial.println(F("[TCP] AUTH timeout"));
        _resetConnection();
        _scheduleReconnect();
      }
      return;
    }

    if (_authenticated &&
        (now - _lastHeartbeatMs >= TCP_HEARTBEAT_INTERVAL_MS)) {
      _sendHeartbeat();
      _lastHeartbeatMs = now;
    }
  }

  // Publishes relay status. Returns true if queued/sent.
  bool publishRelayStatus(const String &status, const String &commandId = "",
                          const String &messageId = "") {
    if (!_authenticated || !_client->connected())
      return false;
    StaticJsonDocument<256> doc;
    doc["type"] = "RELAY_STATUS";
    doc["deviceId"] = _deviceId;
    doc["relays"] = status;
    String mid = messageId.length() ? messageId : _nextId("s");
    doc["messageId"] = mid;
    if (commandId.length())
      doc["commandId"] = commandId;
    return _sendJson(doc);
  }

  bool publishCommandAck(const String &commandId, bool success,
                         const String &reason = "") {
    if (!_authenticated || !_client->connected())
      return false;
    StaticJsonDocument<256> doc;
    doc["type"] = "COMMAND_ACK";
    doc["commandId"] = commandId;
    doc["success"] = success;
    if (reason.length())
      doc["reason"] = reason;
    return _sendJson(doc);
  }

  bool pollCommand(TcpRelayCommand &out) {
    if (!_pendingCommand.hasCommand)
      return false;
    out = _pendingCommand;
    _pendingCommand = TcpRelayCommand();
    return true;
  }

  // Returns true once when a full authoritative relay status sync arrives (e.g. after AUTH).
  bool pollSyncStatus(String &status) {
    if (!_pendingSyncStatus)
      return false;
    status = _syncStatus;
    _pendingSyncStatus = false;
    _syncStatus = "";
    return true;
  }

  void markStatusDirty() { _statusDirty = true; }
  void clearStatusDirty() { _statusDirty = false; }
  bool statusDirty() const { return _statusDirty; }

private:
  WiFiClient _plainClient;
  WiFiClientSecure _secureClient;
  Client *_client = &_plainClient;

  String _deviceId;
  String _deviceKey;
  bool _connected = false;
  bool _authenticated = false;
  bool _statusDirty = false;
  unsigned long _lastConnectAttemptMs = 0;
  unsigned long _connectStartedMs = 0;
  unsigned long _lastHeartbeatMs = 0;
  unsigned long _reconnectDelayMs = TCP_RECONNECT_BASE_MS;
  uint32_t _msgCounter = 0;
  String _lineBuf;
  TcpRelayCommand _pendingCommand;
  bool _pendingSyncStatus = false;
  String _syncStatus = "";

  void _resetConnection() {
    if (_connected) {
      _client->stop();
    }
    _connected = false;
    _authenticated = false;
    _lineBuf = "";
  }

  void _scheduleReconnect() {
    // Exponential backoff with jitter.
    unsigned long jitter = random(0, 1000);
    _reconnectDelayMs = min((unsigned long)TCP_RECONNECT_MAX_MS,
                            _reconnectDelayMs * 2 + jitter);
    if (_reconnectDelayMs < TCP_RECONNECT_BASE_MS)
      _reconnectDelayMs = TCP_RECONNECT_BASE_MS;
  }

  bool _ensureTime() {
    time_t now = time(nullptr);
    if (now > 1700000000)
      return true; // already synced
    configTime(0, 0, "pool.ntp.org", "time.nist.gov");
    Serial.println(
        F("[TCP] Waiting for NTP time (for TLS cert validation)..."));
    unsigned long start = millis();
    while (millis() - start < 10000) {
      delay(250);
      yield();
      now = time(nullptr);
      if (now > 1700000000) {
        Serial.println(F("[TCP] Time synced"));
        return true;
      }
    }
    Serial.println(F("[TCP] NTP sync failed; cannot validate TLS cert"));
    return false;
  }

  void _attemptConnect() {
    Serial.print(F("[TCP] Connecting to "));
    Serial.print(TCP_SERVER_HOST);
    Serial.print(F(":"));
    Serial.println(TCP_SERVER_PORT);

#if TCP_USE_TLS
    if (!_ensureTime()) {
      _scheduleReconnect();
      return;
    }
    _secureClient.stop();
    _secureClient.setTimeout(TCP_CONNECT_TIMEOUT_MS / 1000);
    static BearSSL::X509List trustAnchor(TCP_TLS_ROOT_CA_PEM);
    _secureClient.setTrustAnchors(&trustAnchor);
    _secureClient.setBufferSizes(6144, 512);
    // The installed ESP8266 core does not expose setHandshakeTimeout(); socket
    // timeout and the loop-level AUTH/socket watchdogs bound the handshake
    // instead.
    _client = &_secureClient;
#else
    _plainClient.stop();
    _plainClient.setTimeout(TCP_CONNECT_TIMEOUT_MS / 1000);
    _client = &_plainClient;
#endif

    if (!_client->connect(TCP_SERVER_HOST, TCP_SERVER_PORT)) {
#if TCP_USE_TLS
      static char tlsError[128] = {0};

      int errorCode = _secureClient.getLastSSLError(tlsError, sizeof(tlsError));

      Serial.printf("[TLS] Error code: %d\n", errorCode);
      Serial.printf("[TLS] Error details: %s\n", tlsError);
      Serial.printf("[TLS] Free heap: %u\n", ESP.getFreeHeap());
      Serial.printf("[TLS] Max free block: %u\n", ESP.getMaxFreeBlockSize());
#endif

      Serial.println(F("[TCP] Connect failed"));
      _scheduleReconnect();
      return;
    }

    _connected = true;
    _authenticated = false;
    _connectStartedMs = millis();
    _reconnectDelayMs = TCP_RECONNECT_BASE_MS;
    _lineBuf = "";
    Serial.println(F("[TCP] Socket connected, sending AUTH"));
    _sendAuth();
  }

  bool _sendAuth() {
    StaticJsonDocument<384> doc;
    doc["type"] = "AUTH";
    doc["deviceId"] = _deviceId;
    doc["deviceKey"] = _deviceKey; // never log
    doc["firmwareVersion"] = "1.0.0";
    return _sendJson(doc);
  }

  void _sendHeartbeat() {
    StaticJsonDocument<96> doc;
    doc["type"] = "HEARTBEAT";
    doc["deviceId"] = _deviceId;
    _sendJson(doc);
  }

  bool _sendJson(const JsonDocument &doc) {
    if (_client == nullptr || !_client->connected())
      return false;
    String out;
    serializeJson(doc, out);
    if (out.length() > TCP_MAX_LINE_LENGTH) {
      Serial.println(F("[TCP] Outgoing message too large"));
      return false;
    }
    out += "\n";
    size_t written = _client->print(out);
    return written == out.length();
  }

  void _readIncoming() {
    while (_client->connected() && _client->available() > 0) {
      char c = (char)_client->read();
      if (c == '\r')
        continue;
      if (c == '\n') {
        if (_lineBuf.length() > 0) {
          _handleLine(_lineBuf);
          _lineBuf = "";
        }
        continue;
      }
      if (_lineBuf.length() >= TCP_MAX_LINE_LENGTH) {
        Serial.println(F("[TCP] Incoming line too long, dropping"));
        _lineBuf = "";
        // drain until newline
        while (_client->available() > 0) {
          char d = (char)_client->read();
          if (d == '\n')
            break;
        }
        continue;
      }
      _lineBuf += c;
    }
  }

  void _handleLine(const String &line) {
    StaticJsonDocument<512> doc;
    DeserializationError err = deserializeJson(doc, line);
    if (err) {
      Serial.println(F("[TCP] Bad JSON message"));
      return;
    }
    const char *type = doc["type"] | "";
    if (strcmp(type, "AUTH_ACK") == 0) {
      bool ok = doc["success"] | false;
      if (ok) {
        _authenticated = true;
        _lastHeartbeatMs = millis();
        Serial.println(F("[TCP] AUTH_ACK success"));
        // publish current status after auth
        // caller will publish actual status
        _statusDirty = true;
      } else {
        Serial.println(F("[TCP] AUTH_ACK failed"));
        _resetConnection();
        _scheduleReconnect();
      }
      return;
    }

    if (!_authenticated) {
      Serial.println(F("[TCP] Ignoring unauthenticated message"));
      return;
    }

    if (strcmp(type, "HEARTBEAT_ACK") == 0) {
      return;
    }

    if (strcmp(type, "RELAY_COMMAND") == 0) {
      int relay = doc["relay"] | 0;
      const char *state = doc["state"] | "";
      const char *commandId = doc["commandId"] | "";
      if (relay < 1 || relay > 4 ||
          (strcmp(state, "ON") != 0 && strcmp(state, "OFF") != 0) ||
          strlen(commandId) == 0) {
        publishCommandAck(String(commandId), false, "Invalid command");
        return;
      }
      _pendingCommand.hasCommand = true;
      _pendingCommand.relay = relay;
      _pendingCommand.on = strcmp(state, "ON") == 0;
      _pendingCommand.commandId = String(commandId);
      return;
    }

    // Full authoritative status pushed by backend after AUTH (offline catch-up).
    if (strcmp(type, "SYNC_STATUS") == 0) {
      const char *relays = doc["relays"] | "";
      if (strlen(relays) != 4) {
        Serial.println(F("[TCP] Invalid SYNC_STATUS payload"));
        return;
      }
      for (int i = 0; i < 4; i++) {
        if (relays[i] != '0' && relays[i] != '1') {
          Serial.println(F("[TCP] Invalid SYNC_STATUS payload"));
          return;
        }
      }
      _syncStatus = String(relays);
      _pendingSyncStatus = true;
      return;
    }

    if (strcmp(type, "COMMAND_ACK") == 0) {
      // server ack to our status message; nothing required
      return;
    }

    if (strcmp(type, "ERROR") == 0) {
      Serial.println(F("[TCP] Server error message received"));
      return;
    }
  }

  String _nextId(const char *prefix) {
    _msgCounter++;
    String id(prefix);
    id += "-";
    id += String((unsigned long)millis());
    id += "-";
    id += String((unsigned long)_msgCounter);
    return id;
  }
};

#endif // TCP_CLIENT_H
