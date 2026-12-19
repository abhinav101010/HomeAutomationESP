-- Manual migration (not auto-applied): remove legacy OTA approval/job state.
-- Run only after confirming no non-OTA code depends on these tables.
DROP TABLE IF EXISTS ota_update_jobs;
