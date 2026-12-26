# Smart Home Scheduler (Phase 1–2 implementation)

Additive feature: server-side scheduling of the existing relay command path.
No changes to auth/JWT, password reset, Gmail, ESP firmware, relay GPIO/active-low
semantics, TCP/TLS/Netty protocol, OTA, or the existing relay command API.

## Data model (MySQL, additive)

`hae_schedulers`
- `s_id` PK, `s_user_id` (owner), `s_name`
- `s_time` TIME, `s_date` DATE (ONCE only), `s_timezone` IANA id
- `s_repeat_type` ENUM(ONCE, DAILY, WEEKLY, CUSTOM)
- `s_repeat_days` VARCHAR (comma-separated 1=Mon..7=Sun; WEEKLY/CUSTOM only)
- `s_relay_states` CHAR(4) — position 0=D1, 1=D4, 2=D6, 3=D7 (`1`=ON, `0`=OFF)
- `s_enabled`, `s_completed`, `s_next_run_at` (UTC Instant), `s_last_run_at`
- `s_claimed_at` (idempotency claim; cleared on finalize)
- `s_created_at`, `s_updated_at`
- indexes: `(s_user_id, s_next_run_at)`, `(s_user_id, s_enabled)`

`hae_scheduler_devices` — junction `sd_scheduler_id`, `sd_device_id`,
UNIQUE(scheduler, device), ON DELETE CASCADE. Enables device-ownership checks
without storing JSON.

`hae_scheduler_execution_history`
- `seh_id` PK, `seh_scheduler_id`, `seh_occurrence_at` (UTC), `seh_executed_at`
- `seh_status` ENUM(PENDING, SUCCESS, PARTIAL, FAILED, SKIPPED)
- `seh_device_results` JSON (deviceId/deviceName/status/message per device)
- `seh_failure_reason`
- UNIQUE(scheduler_id, occurrence_at) — idempotency / duplicate guard

Schema is created/updated by Hibernate `ddl-auto=update` (existing setting);
no existing table is altered or dropped.

## REST API (JWT-authenticated, `/api/schedulers`)

Identity comes from the security context (`UserPrincipal.getId()`), never the body.
All schedulers/devices are ownership-scoped; devices must belong to the caller.

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/schedulers` | List the user's schedulers (with devices, online flags) |
| GET | `/api/schedulers/{id}` | Get one scheduler |
| POST | `/api/schedulers` | Create (`deviceIds` required, non-empty) |
| PUT | `/api/schedulers/{id}` | Update (replaces device list) |
| DELETE | `/api/schedulers/{id}` | Delete (cascades devices/history) |
| PATCH | `/api/schedulers/{id}/status` | `{ "enabled": true/false }` |
| PATCH | `/api/schedulers/{id}/reactivate` | One-time only: `{ date, time, timezone }` (future) |
| GET | `/api/schedulers/{id}/history` | Execution history (newest first) |

Responses never include device credentials/keys (`d_device_key_hash`,
`d_http_device_key_hash`, Wi-Fi password).

## Recurrence, timezone, DST, missed policy

- Recurrence is evaluated in the scheduler's stored IANA timezone (server timezone
  is irrelevant). The client sends an IANA id; invalid ids are rejected (400).
- `ONCE`: the date/time is absolute in that timezone; after execution the schedule
  is completed and disabled, and must be reactivated with a new future occurrence.
- `DAILY`: next occurrence strictly after the current time, same local wall clock.
- `WEEKLY`/`CUSTOM`: next matching weekday (Mon=1..Sun=7) at the local time.
- DST: local time is resolved with `ZonedDateTime`. Spring-forward gaps shift
  forward (e.g. 02:30 → 03:30); fall-back overlaps resolve to the first offset.
  Next occurrence is always strictly in the future.
- Missed occurrences: an occurrence more than `app.scheduler.missed-threshold-ms`
  (default 5 min) in the past is **not replayed**. It is recorded as `SKIPPED`
  with reason "Missed occurrence … not replayed" and the schedule advances to the
  next future occurrence. This applies to both one-time and repeating schedules,
  preventing stale/late relay changes after downtime.

## Execution engine

- `SchedulerExecutionService` polls every `app.scheduler.poll-interval-ms`
  (default 5000 ms) via `@Scheduled`.
- Claim: a single conditional UPDATE (`enabled`, due, and
  `claimed_at IS NULL OR claimed_at < now - claim-stale`) atomically claims one
  scheduler and writes a `PENDING` history row in the same short transaction.
- Network I/O happens **outside** any DB transaction. Each device gets all four
  relay states through the existing `DeviceCommandService` → `TcpCommandService`
  → `DeviceConnectionManager` path (no new TCP connection). Per-device results
  are independent: one offline device does not abort the others; offline devices
  are recorded as `OFFLINE` (not success).
- Finalize (short transaction): update the scheduler (`last_run_at`,
  `next_run_at` advanced for recurring, `completed`/`enabled=false`/`next_run_at
  = null` for ONCE) and update the `PENDING` history row to `SUCCESS`,
  `PARTIAL`, or `FAILED`.
- Idempotency / duplicates:
  - Concurrent polls/instances: only one can win the atomic claim.
  - Every occurrence has exactly one history row (UNIQUE constraint).
  - A crash after the claim commit leaves a `PENDING` row; the next poll detects
    it, marks it `SKIPPED` ("Interrupted execution; not replayed"), and advances
    the scheduler without re-executing. A crash before the claim commit rolls
    back both and can retry safely.
- Known limitation: if the process dies while a TCP command is in flight, the
  occurrence is recorded as SKIPPED rather than retried (at-most-once per
  occurrence) to avoid duplicate relay writes. Reactivate/reschedule is available
  for one-time schedules.

## Configuration (`application.properties`)

- `app.scheduler.enabled` (default true)
- `app.scheduler.poll-interval-ms` (default 5000)
- `app.scheduler.claim-stale-ms` (default 120000)
- `app.scheduler.missed-threshold-ms` (default 300000)

## Android

- Drawer entry **Schedules** → `SchedulerFragment` (list, swipe-to-refresh,
  empty/error/progress states, FAB with plus icon).
- `SchedulerFormActivity` is the reusable add/edit screen: name, 12/24-hour-aware
  time picker, date picker (ONCE), repeat type (Once/Daily/Weekly/Custom days),
  weekday chips, read-only IANA timezone, four relay switches **D1/D4/D6/D7**
  (positions 0–3, no protocol/GPIO changes), multi-device picker with
  Select All/Deselect All, and an enabled switch.
- Actions: edit, delete (confirm), execution history (per-device results),
  reactivate (completed one-time schedules only, new date/time).
- Mutations refresh the list; unauthorized responses sign out.
- The app sends the device's IANA timezone on create and preserves the stored
  timezone on edit.

## Tests (backend)

- `SchedulerServiceTest`: recurrence (daily/weekly/custom, DST gap/fallback),
  validation (devices owned, relay states, timezone, days, future ONCE),
  enable/disable, reactivation, ownership.
- `SchedulerControllerTest`: CRUD/status/reactivate/history wiring, principal
  identity, 404 for another user's scheduler.
- `SchedulerExecutionServiceTest`: recurring success advances and records history;
  ONCE completion disables; offline/partial/unacknowledged handling; non-claimable
  skip; already-executed repair; missed occurrence SKIPPED + advance; interrupted
  PENDING not re-executed.

- `./gradlew clean test bootJar` → BUILD SUCCESSFUL; 134 tests pass
  (including `SchedulerServiceTest`, `SchedulerControllerTest`, and
  `SchedulerExecutionServiceTest` with interrupted-PENDING repair and missed-skip cases).
- Android: `./gradlew clean assembleDebug` → BUILD SUCCESSFUL; debug APK at
  `HomeAutomationApp/app/build/outputs/apk/debug/app-debug.apk`.
- Manifest registers `.SchedulerFormActivity`; drawer entry **Schedules** (`nav_schedulers`).
- Additive-only: new tables via Hibernate `ddl-auto=update`; no existing table altered/dropped;
  no auth/Gmail/firmware/TCP/GPIO/protocol changes. No production deploy, restart,
  or production env-var change was performed.

## Safety constraints preserved

- Reuses the existing TCP/relay path; no second relay-command architecture.
- No firmware, GPIO, active-low, TCP/TLS/Netty, OTA, Gmail, password-reset,
  auth/JWT, or existing-device schema changes.
- No production deployment, restart, or production env-var changes.