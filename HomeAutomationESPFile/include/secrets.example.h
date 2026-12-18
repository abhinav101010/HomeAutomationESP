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

// Firmware version compiled into this image. Use semantic versioning (MAJOR.MINOR.PATCH).
#ifndef FIRMWARE_VERSION
#define FIRMWARE_VERSION "1.0.0"
#endif

// OTA signing public key (SPKI PEM, RSA-2048+). Must match the backend private key
// configured in app.ota.signing-private-key / OTA_SIGNING_PRIVATE_KEY.
// Leave empty to disable OTA checks safely (the device will not install updates).
#ifndef OTA_SIGNING_PUBLIC_KEY_PEM
#define OTA_SIGNING_PUBLIC_KEY_PEM ""
#endif

#endif // SECRETS_EXAMPLE_H
