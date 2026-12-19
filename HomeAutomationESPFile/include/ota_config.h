#ifndef OTA_CONFIG_H
#define OTA_CONFIG_H

#include <stddef.h>
#include <stdint.h>

// -----------------------------------------------------------------------------
// OTA configuration shared by PlatformIO src/main.cpp and the legacy .ino
// -----------------------------------------------------------------------------
// Firmware version uses semantic versioning (MAJOR.MINOR.PATCH). Override in
// secrets.h or with -DFIRMWARE_VERSION='"x.y.z"'.
#ifndef FIRMWARE_VERSION
#define FIRMWARE_VERSION "1.0.0"
#endif

// Transport/environment is compile-time selected.
// - Production (OTA_USE_HTTPS=1, default):
//     Normal device communication:  HTTP  to homeautomationesp.freeutils.store:80
//     OTA communication:            HTTPS to homeautomationesp.freeutils.store:443
// - Local trusted LAN (OTA_USE_HTTPS=0): plain HTTP to the configured local backend.
#ifndef OTA_USE_HTTPS
#define OTA_USE_HTTPS 1
#endif

#if OTA_USE_HTTPS
// Normal communication: HTTP (default port 80, not appended to URL)
static const char *API_BASE_URL = "http://homeautomationesp.freeutils.store";
// OTA communication: HTTPS exclusively (default port 443, not appended to URL)
static const char *OTA_API_BASE_URL = "https://homeautomationesp.freeutils.store";
#else
// Local development: both normal and OTA over plain HTTP to local backend
static const char *API_BASE_URL = "http://192.168.1.2:18080";
static const char *OTA_API_BASE_URL = "http://192.168.1.2:18080";
#endif
static const char *OTA_TARGET_DEVICE_TYPE = "ESP8266";

// Exact ESP authentication header names used by the backend filter.
// OTA headers (HTTPS only):
static const char *OTA_HEADER_BOOTSTRAP_KEY = "X-ESP-Bootstrap-Key";
static const char *OTA_HEADER_DEVICE_KEY = "X-ESP-Device-Key";
// Normal communication uses the existing permanent device key over HTTP.
// This is intentionally the same credential name as OTA device-key auth;
// security tradeoff: key is exposed on LAN HTTP traffic, but no separate
// provisioning system is required. Never log or URL-encode the key value.

// Timing and limits.
static const unsigned long OTA_CHECK_INTERVAL_MS = 60000UL;
static const unsigned long OTA_HTTP_TIMEOUT_MS = 30000UL;
static const uint32_t OTA_MAX_FIRMWARE_SIZE = 1024UL * 1024UL;
static const size_t OTA_SIGNATURE_MAX_BYTES = 512;
static const size_t OTA_BUFFER_SIZE = 1024;

// Controlled OTA diagnostic mode. When enabled (1), automatic periodic OTA
// checks are disabled so that OTA GET can be triggered manually via Serial
// ('o' character). Wi-Fi connection, configuration polling, and relay
// behavior remain unchanged. Production default is disabled (0) so automatic
// OTA checks run on the normal scheduler. Diagnostic mode can still be enabled
// explicitly with -DOTA_DIAG_MODE=1 (or an override before this header).
#ifndef OTA_DIAG_MODE
#define OTA_DIAG_MODE 0
#endif

// Publisher public key (SPKI PEM, RSA-2048+). Embed the public half of the
// server's OTA_SIGNING_PRIVATE_KEY. Empty means OTA is disabled safely.
#ifndef OTA_SIGNING_PUBLIC_KEY_PEM
#define OTA_SIGNING_PUBLIC_KEY_PEM ""
#endif
static const char OTA_SIGNING_PUBLIC_KEY[] = OTA_SIGNING_PUBLIC_KEY_PEM;

// TLS trust anchor for the HTTPS firmware host. ISRG Root X1 validates the
// Let's Encrypt chain currently served by homeautomationesp.freeutils.store.
// Override with OTA_TLS_ROOT_CA_PEM_OVERRIDE (a C string literal) in secrets.h
// if the production certificate chain changes.
#ifdef OTA_TLS_ROOT_CA_PEM_OVERRIDE
#define OTA_TLS_ROOT_CA_PEM OTA_TLS_ROOT_CA_PEM_OVERRIDE
#else
static const char OTA_TLS_ROOT_CA_PEM[] = R"PEM(
-----BEGIN CERTIFICATE-----
MIIFazCCA1OgAwIBAgIRAIIQz7DSQONZRGPgu2OCiwAwDQYJKoZIhvcNAQELBQAw
TzELMAkGA1UEBhMCVVMxKTAnBgNVBAoTIEludGVybmV0IFNlY3VyaXR5IFJlc2Vh
cmNoIEdyb3VwMRUwEwYDVQQDEwxJU1JHIFJvb3QgWDEwHhcNMTUwNjA0MTEwNDM4
WhcNMzUwNjA0MTEwNDM4WjBPMQswCQYDVQQGEwJVUzEpMCcGA1UEChMgSW50ZXJu
ZXQgU2VjdXJpdHkgUmVzZWFyY2ggR3JvdXAxFTATBgNVBAMTDElTUkcgUm9vdCBY
MTCCAiIwDQYJKoZIhvcNAQEBBQADggIPADCCAgoCggIBAK3oJHP0FDfzm54rVygc
h77ct984kIxuPOZXoHj3dcKi/vVqbvYATyjb3miGbESTtrFj/RQSa78f0uoxmyF+
0TM8ukj13Xnfs7j/EvEhmkvBioZxaUpmZmyPfjxwv60pIgbz5MDmgK7iS4+3mX6U
A5/TR5d8mUgjU+g4rk8Kb4Mu0UlXjIB0ttov0DiNewNwIRt18jA8+o+u3dpjq+sW
T8KOEUt+zwvo/7V3LvSye0rgTBIlDHCNAymg4VMk7BPZ7hm/ELNKjD+Jo2FR3qyH
B5T0Y3HsLuJvW5iB4YlcNHlsdu87kGJ55tukmi8mxdAQ4Q7e2RCOFvu396j3x+UC
B5iPNgiV5+I3lg02dZ77DnKxHZu8A/lJBdiB3QW0KtZB6awBdpUKD9jf1b0SHzUv
KBds0pjBqAlkd25HN7rOrFleaJ1/ctaJxQZBKT5ZPt0m9STJEadao0xAH0ahmbWn
OlFuhjuefXKnEgV4We0+UXgVCwOPjdAvBbI+e0ocS3MFEvzG6uBQE3xDk3SzynTn
jh8BCNAw1FtxNrQHusEwMFxIt4I7mKZ9YIqioymCzLq9gwQbooMDQaHWBfEbwrbw
qHyGO0aoSCqI3Haadr8faqU9GY/rOPNk3sgrDQoo//fb4hVC1CLQJ13hef4Y53CI
rU7m2Ys6xt0nUW7/vGT1M0NPAgMBAAGjQjBAMA4GA1UdDwEB/wQEAwIBBjAPBgNV
HRMBAf8EBTADAQH/MB0GA1UdDgQWBBR5tFnme7bl5AFzgAiIyBpY9umbbjANBgkq
hkiG9w0BAQsFAAOCAgEAVR9YqbyyqFDQDLHYGmkgJykIrGF1XIpu+ILlaS/V9lZL
ubhzEFnTIZd+50xx+7LSYK05qAvqFyFWhfFQDlnrzuBZ6brJFe+GnY+EgPbk6ZGQ
3BebYhtF8GaV0nxvwuo77x/Py9auJ/GpsMiu/X1+mvoiBOv/2X/qkSsisRcOj/KK
NFtY2PwByVS5uCbMiogziUwthDyC3+6WVwW6LLv3xLfHTjuCvjHIInNzktHCgKQ5
ORAzI4JMPJ+GslWYHb4phowim57iaztXOoJwTdwJx4nLCgdNbOhdjsnvzqvHu7Ur
TkXWStAmzOVyyghqpZXjFaH3pO3JLF+l+/+sKAIuvtd7u+Nxe5AW0wdeRlN8NwdC
jNPElpzVmbUq4JUagEiuTDkHzsxHpFKVK7q4+63SM1N95R1NbdWhscdCb+ZAJzVc
oyi3B43njTOQ5yOf+1CceWxG1bQVs5ZufpsMljq4Ui0/1lvh+wjChP4kqKOJ2qxq
4RgqsahDYVvTH9w7jXbyLeiNdd8XM2w9U/t7y0Ff/9yi0GE44Za4rF2LN9d11TPA
mRGunUHBcnWEvgJBQl9nJEiU0Zsnvgc/ubhPgXRR4Xq37Z0j4r7g1SgEEzwxA57d
emyPxgcYxn/eR44/KJ4EBs+lVDR3veyJm+kXQ99b21/+jh5Xos1AnX5iItreGCc=
-----END CERTIFICATE-----
)PEM";
#endif

#endif // OTA_CONFIG_H
