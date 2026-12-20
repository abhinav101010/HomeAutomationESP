-- Manual migration (NOT auto-applied): remove legacy OTA firmware-update artifacts.
-- Run only after deploying the application version that no longer references these tables/columns.
-- This script removes OTA-only schema artifacts. It does NOT touch hae_users, hae_devices rows,
-- authentication data, Wi-Fi credentials, device keys, or relay/status data.

DROP TABLE IF EXISTS ota_update_jobs;
DROP TABLE IF EXISTS firmware_releases;

-- Optional (manual, only after confirming no external dependency):
-- The application no longer reads/writes d_firmware_version.
-- ALTER TABLE hae_devices DROP COLUMN d_firmware_version;

-- hae_esp_session_tokens is not referenced by the application codebase and was not
-- required for normal ESP config polling or Android/device authentication flows.
-- Uncomment ONLY after confirming no external/manual dependency exists:
-- DROP TABLE IF EXISTS hae_esp_session_tokens;
