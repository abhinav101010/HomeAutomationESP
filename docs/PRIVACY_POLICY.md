# SmartGhar Privacy Policy (Project Reference)

> This file documents how the SmartGhar (HomeAutomationESP) application and backend handle user data in source, including the self-service account deletion feature. Replace or host this document with your published privacy-policy URL before Play Store submission if you have a hosted policy page.

## 1. Data stored by the service

- **Account profile and credentials (`hae_users`):** name, phone number (unique), email address (unique), BCrypt password hash, token version. Plaintext passwords are never stored.
- **Devices (`hae_devices`):** device name, device unique ID, Wi-Fi SSID and Wi-Fi password (stored so the server can deliver configuration to your device), relay status, BCrypt hashes of device keys (device key and HTTP device key; raw keys are never stored), owning user ID (`d_owner`).
- **Schedules (`hae_schedulers`, `hae_scheduler_devices`):** schedule name, time, timezone, repeat configuration, relay states, enabled/completed state, next/last run timestamps, and the links to your selected devices.
- **Schedule execution history (`hae_scheduler_execution_history`):** occurrence/execution timestamps, per-device execution outcome/status, and failure summaries (for example, a device being offline).
- **Password reset tokens (`hae_password_reset_tokens`):** SHA-256 hashes of reset tokens, expiry and usage timestamps, and requesting IP address. Raw reset tokens are never stored.

## 2. Data stored locally on the Android device

- **Session:** JWT and basic user details (user ID, name, phone, email) in encrypted SharedPreferences (`home_automation_session`).
- **Device organization:** pinned device IDs and sort direction in SharedPreferences (`device_pins`).

## 3. How data is used

- Authenticating users and issuing/revoking JWT sessions.
- Authenticating and provisioning ESP devices and maintaining their TCP connections.
- Sending user-initiated and scheduled relay commands and recording schedule execution outcomes.
- Delivering password-reset emails when requested.

## 4. Self-service account and data deletion

Users can permanently delete their account and all server-side data associated with it from inside the Android app:

**Navigation drawer → Delete Account**

The flow requires:
1. Reviewing a warning explaining exactly what is deleted and that the action is irreversible.
2. Entering the account's **current password** (reauthentication).
3. Confirming a checkbox acknowledging permanence and approving a **final confirmation dialog**.

The app calls `DELETE /api/auth/account` with the password in the JSON request body and the user's JWT in the `Authorization` header. The backend identifies the user **only** from the authenticated JWT principal (never from client-supplied user IDs) and verifies the password against the stored BCrypt hash.

### On confirmed server success

- **Server database (single atomic transaction, FK-safe order):**
  - All of the user's schedulers are disabled to stop new executions.
  - Execution history rows for the user's schedulers are deleted.
  - Scheduler-to-device links are deleted, then the scheduler rows themselves.
  - All password reset tokens for the user are deleted.
  - All devices owned by the user (`d_owner = userId`) are deleted, including device key hashes and stored Wi-Fi settings.
  - The user row (`hae_users`) is deleted.
  - Scheduler execution in flight cannot recreate deleted scheduler or history rows (disabled/missing schedulers are skipped at finalize time).
- **Active connections and tokens:**
  - After the database transaction commits, all active Netty TCP sessions belonging to the user's devices are closed and evicted from the connection registry.
  - Any future reconnect, ESP HTTP config poll, or scheduler trigger fails authentication because the device rows no longer exist.
  - Previously issued JWTs immediately stop authenticating because the user record no longer exists (`JwtAuthenticationFilter` checks the user in the database).
  - Previously issued password-reset links no longer work because their tokens were deleted.
- **Android local data:**
  - Session token and user profile are cleared from encrypted SharedPreferences.
  - Pin and sort preferences are cleared from SharedPreferences.
  - The password field is cleared and the user is returned to the Login screen with the task back stack cleared.

### On failure or cancellation

- If the password is wrong, the session is unauthenticated, or a database/network error occurs, the database transaction rolls back and **nothing is deleted**.
- The Android session, local pins, and local settings are **not** cleared unless the server confirms success.
- The password field is cleared and the user can correct their password and retry, or leave the screen without deleting anything.
