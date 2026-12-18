# OTA firmware updates

Normal device/config sync and OTA use the same compile-time environment switch
in the ESP firmware (`OTA_USE_HTTPS`, default `1`):

- Production (`nodemcuv2`): HTTPS to
  `https://homeautomationesp.freeutils.store:443`, strict TLS validation.
- Local trusted LAN (`nodemcuv2-local`): HTTP to
  `http://192.168.1.2:18080`, no TLS/NTP requirement for OTA.

There is no insecure TLS fallback. If time sync, trust anchor, signature key,
SHA-256, capacity check or signature verification fails, the device does not
install anything. Firmware authenticity still requires SHA-256 and RSA
signature verification in both environments.

## 1. Generate the signing key (server side)

```bash
mkdir -p ~/.homeautomation/ota
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 \
  -out ~/.homeautomation/ota/signing-private.pem
chmod 600 ~/.homeautomation/ota/signing-private.pem

# Base64-encoded PKCS#8 DER is convenient for a single-line environment value.
openssl pkcs8 -topk8 -nocrypt \
  -in ~/.homeautomation/ota/signing-private.pem \
  -outform DER | base64 > ~/.homeautomation/ota/signing-private.b64
```

Never commit the private key or add it to the Android/ESP source tree.

Derive the public half for firmware images:

```bash
openssl pkey -in ~/.homeautomation/ota/signing-private.pem -pubout \
  -out ~/.homeautomation/ota/signing-public.pem

# Print it as a C string literal for secrets.h.
awk '{printf "%s\\n", $0}' ~/.homeautomation/ota/signing-public.pem
```

In `HomeAutomationESPFile/include/secrets.h` (gitignored), set:

```c
#ifndef OTA_SIGNING_PUBLIC_KEY_PEM
#define OTA_SIGNING_PUBLIC_KEY_PEM "-----BEGIN PUBLIC KEY-----\n...\n-----END PUBLIC KEY-----\n"
#endif
```

The public key must be a PEM-encoded SubjectPublicKeyInfo (SPKI) RSA public
key, e.g. the output of `openssl pkey -pubout`. The ESP converts it with
BearSSL `PublicKey`, requires it to be RSA, verifies `SHA256withRSA`
PKCS#1 v1.5 signatures, and rejects mismatched keys.

`ota_config.h` already contains the ISRG Root X1 trust anchor for the current
production certificate chain. Override it only with
`OTA_TLS_ROOT_CA_PEM_OVERRIDE` if that chain changes.

## 2. Configure the backend

Local development can copy `.env.example` to `.env` and fill in:

```dotenv
OTA_SIGNING_PRIVATE_KEY=<contents of signing-private.b64>
OTA_ADMIN_USER_IDS=1
OTA_FIRMWARE_DIR=./build/ota-firmware
OTA_DOWNLOAD_BASE_URL=https://homeautomationesp.freeutils.store
```

`OTA_ADMIN_USER_IDS` is a comma-separated list of numeric user IDs allowed to
upload/publish firmware. Normal JWT login still applies. Firmware binaries are
written under `OTA_FIRMWARE_DIR`, outside the served web resources, and are only
returned by the short-lived, per-job download endpoint.

`FirmwareSigner` loads the configured private key once at Spring startup, so
restart the backend after changing `OTA_SIGNING_PRIVATE_KEY`. The key must be
a PKCS#8 RSA private key in PEM or Base64-encoded DER form, RSA-2048 or
stronger. The backend signs raw firmware bytes with `SHA256withRSA` and stores
the Base64 signature with the release.

For local testing, use the local profile and local OTA settings:

```dotenv
SPRING_PROFILES_ACTIVE=local
OTA_SIGNING_PRIVATE_KEY=<contents of signing-private.b64>
OTA_ADMIN_USER_IDS=<numeric user ID>
OTA_FIRMWARE_DIR=./build/ota-firmware
OTA_ALLOW_HTTP=true
OTA_DOWNLOAD_BASE_URL=http://192.168.1.2:18080
```

`application-local.properties` already enables HTTP and uses that base URL;
environment values override profile properties where applicable.

## 3. Publish a release

```bash
curl -X POST http://192.168.1.2:18080/api/admin/firmware/releases \
  -H "Authorization: Bearer $ADMIN_JWT" \
  -F file=@firmware.bin \
  -F version=1.1.0 \
  -F priority=RECOMMENDED \
  -F releaseNotes="Stable OTA rollout"

curl -X POST http://192.168.1.2:18080/api/admin/firmware/releases/1/publish \
  -H "Authorization: Bearer $ADMIN_JWT"
```

Publishing creates one `AVAILABLE` OTA job for every registered device and
deactivates/supersedes any previous active release. `CRITICAL`, `RECOMMENDED`
and `OPTIONAL` are supported priorities.

## 4. Owner approval and device rollout

The Android app shows firmware version and an update indicator on each device
card. The update dialog shows installed/available versions, priority, release
notes and status. An owner must explicitly tap **Approve**; **Later** keeps the
update visible and available.

Approved devices discover the update on their next OTA check (about every 60
seconds), then:

1. Sync time with NTP (required for certificate-date validation).
2. HTTPS GET `/api/esp/ota/{deviceId}/check` with the existing exact auth
   headers (`X-ESP-Bootstrap-Key` or `X-ESP-Device-Key`).
3. Download the binary using a 15-minute single-use-style token scoped to that
   job. Only a BCrypt hash of the token is stored server-side.
4. Verify the SHA-256 and the RSA-2048 `SHA256withRSA` publisher signature.
5. Check free sketch space, write the image plus signature, and call
   `Update.end()` so BearSSL verifies the signature before the boot switch.
6. Report `SUCCESS` with the new version and reboot. Any failure is reported as
   `FAILED` and the running firmware is left untouched.

## Approval endpoints

Owner approval requires the owner’s normal JWT bearer token:

```text
POST /api/ota/devices/{deviceDbId}/updates/{jobId}/approve
POST /api/ota/devices/{deviceDbId}/updates/{jobId}/postpone
POST /api/ota/devices/{deviceDbId}/updates/{jobId}/cancel
```

There is no request body for approve/postpone/cancel. The Android app calls
these with its normal `Authorization: Bearer ...` header.

ESP OTA endpoints use the existing ESP headers (`X-ESP-Bootstrap-Key` or
`X-ESP-Device-Key`):

```text
GET  /api/esp/ota/{deviceId}/check
GET  /api/esp/ota/{deviceId}/download/{jobId}?token=<scoped-token>
POST /api/esp/ota/{deviceId}/status
POST /api/esp/ota/{deviceId}/version
```

## Build checks

```bash
cd backend && ./gradlew clean test bootJar
cd HomeAutomationApp && ./gradlew :app:assembleDebug
cd HomeAutomationESPFile && pio run -e nodemcuv2
cd HomeAutomationESPFile && pio run -e nodemcuv2-local
```
