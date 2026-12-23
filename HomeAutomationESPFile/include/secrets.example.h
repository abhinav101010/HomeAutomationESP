#ifndef SECRETS_EXAMPLE_H
#define SECRETS_EXAMPLE_H

// -----------------------------------------------------------------------------
// Secrets example template
// -----------------------------------------------------------------------------
// Copy this file to secrets.h and fill in your own values.
// secrets.h is gitignored; this template is tracked so new developers know
// what values are required.
//
// Fallback Wi-Fi (used when saved credentials fail to connect).
#ifndef FALLBACK_WIFI_SSID
#define FALLBACK_WIFI_SSID ""
#endif
#ifndef FALLBACK_WIFI_PASSWORD
#define FALLBACK_WIFI_PASSWORD ""
#endif

// ESP bootstrap key. Must match the backend property app.esp.bootstrap-key
// (ESP_BOOTSTRAP_KEY environment variable).
#ifndef ESP_BOOTSTRAP_KEY
#define ESP_BOOTSTRAP_KEY ""
#endif

// ArduinoOTA password (LAN firmware update from a MacBook on the same Wi-Fi).
// Must be non-empty; ArduinoOTA is disabled when empty.
#ifndef OTA_PASSWORD
#define OTA_PASSWORD ""
#endif

// ElegantOTA password (browser firmware upload at http://ESP_IP/update).
// Must be non-empty; the ElegantOTA portal is disabled when empty.
// HTTP Basic Auth uses an empty username and this password.
#ifndef ELEGANTOTA_PASSWORD
#define ELEGANTOTA_PASSWORD ""
#endif


#endif // SECRETS_EXAMPLE_H
