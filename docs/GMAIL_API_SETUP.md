# Gmail API Setup for Password-Reset Email Delivery

This guide walks you through obtaining Google Gmail API OAuth 2.0 credentials
(offline access with a refresh token) so the HomeAutomation backend can send
password-reset emails over HTTPS (port 443) instead of SMTP.

> **Why:** Outbound SMTP ports (25/465/587) are blocked on the DigitalOcean
> production host. The Gmail API uses standard HTTPS, which is not blocked.

---

## 1. Create a Google Cloud Project

1. Go to the [Google Cloud Console](https://console.cloud.google.com/).
2. Click the project selector (top-left) → **New Project**.
3. Project name: `HomeAutomation` (or any name).
4. Click **Create**.

---

## 2. Enable the Gmail API

1. In the GCP Console, go to **APIs & Services → Library**.
2. Search for **Gmail API** and open it.
3. Click **Enable**.

---

## 3. Configure the OAuth Consent Screen

1. Go to **APIs & Services → OAuth consent screen**.
2. Choose **External** (unless you have a Google Workspace org).
3. Fill in:
   - **App name:** HomeAutomation
   - **User support email:** your email
   - **Developer contact:** your email
4. Click **Save and Continue**.
5. **Scopes:** Click **Add or Remove Scopes**, then add:
   - `https://www.googleapis.com/auth/gmail.send`
6. Click **Save and Continue**.
7. **Test users:** Add your own Google account (`abhinav101010yadav@gmail.com`) so
   you can use the app while it's in testing mode.
8. Click **Save and Continue**, then **Back to Dashboard**.

> The app will remain in "Testing" status unless you submit it for Google
> verification. In testing mode, you can add up to 100 test users. Your own
> account must be listed as a test user.

---

## 4. Create OAuth 2.0 Credentials

1. Go to **APIs & Services → Credentials**.
2. Click **Create Credentials → OAuth client ID**.
3. **Application type:** choose one of the following:

   | Type | Use when |
   |------|----------|
   | **Desktop app** | You will run the OAuth flow locally on your machine to obtain the refresh token. Simplest for a self-hosted backend. |
   | **Web application** | You are automating the OAuth flow with a redirect endpoint you control. |

4. For **Desktop app**: name it `HomeAutomation-Gmail-API`. No redirect URI is needed.
   For **Web application**: add an authorized redirect URI such as
   `http://localhost:8080/oauth2/callback` (you must implement this endpoint yourself
   if you choose this route).
5. Click **Create**.
6. Copy the **Client ID** and **Client Secret** — you will need them for the env vars.

---

## 5. Obtain the Refresh Token (Offline Access)

The backend uses a refresh token to obtain new access tokens automatically.
You must complete the OAuth 2.0 authorization code flow **once** to get it.

### Option A: Using Google's OAuth 2.0 Playground (quickest)

1. Go to [OAuth 2.0 Playground](https://developers.google.com/oauthplayground).
2. Click the gear icon (⚙️) → **OAuth Client ID** and **OAuth Client Secret**.
   Paste the values from step 4.
3. Check **Use your own OAuth credentials**.
4. In **Step 1**, select the scope:
   - `https://www.googleapis.com/auth/gmail.send`
5. Click **Authorize APIs** → sign in with `abhinav101010yadav@gmail.com` → **Allow**.
6. In **Step 2**, click **Exchange authorization code for tokens**.
7. Copy the **Refresh token** — this is your `GMAIL_REFRESH_TOKEN`.

### Option B: Using a custom script

Run the authorization code flow against
`https://accounts.google.com/o/oauth2/v2/auth` with `access_type=offline` and
`prompt=consent`, then exchange the code at
`https://oauth2.googleapis.com/token`. The token response includes `refresh_token`.

> **Save the refresh token securely.** Google only shows it once. If you lose it,
> you must repeat this flow to obtain a new one.

---

## 6. Configure Environment Variables

Set the following environment variables where the backend runs:

| Variable | Description | Example |
|----------|-------------|---------|
| `GMAIL_API_ENABLED` | Set to `true` to enable Gmail API delivery | `true` |
| `GMAIL_SENDER_ADDRESS` | The Gmail address that sends reset emails | `abhinav101010yadav@gmail.com` |
| `GMAIL_CLIENT_ID` | OAuth 2.0 client ID | `...apps.googleusercontent.com` |
| `GMAIL_CLIENT_SECRET` | OAuth 2.0 client secret | `GOCSPX-...` |
| `GMAIL_REFRESH_TOKEN` | OAuth 2.0 refresh token (from step 5) | `1//...` |
| `PASSWORD_RESET_BASE_URL` | Public HTTPS page for the reset link | `https://your-domain.example/reset-password` |

### Local development (`.env`)

Copy `.env.example` to `.env` and fill in the values:

```bash
cp .env.example .env
# Edit .env with your GMAIL_* values
set -a; source .env; set +a
cd backend && ./gradlew bootRun
```

> `GMAIL_API_ENABLED=false` in `.env.example` — email delivery is disabled by
> default locally. Set to `true` only after configuring credentials.

### Production (`/etc/homeautomation.env`)

On the DigitalOcean production host, add the `GMAIL_*` variables to
`/etc/homeautomation.env` (the systemd `EnvironmentFile`). Do **not** add secrets
to the repository — they come from this file only.

```ini
# /etc/homeautomation.env (production, managed by systemd)
GMAIL_API_ENABLED=true
GMAIL_SENDER_ADDRESS=abhinav101010yadav@gmail.com
GMAIL_CLIENT_ID=...
GMAIL_CLIENT_SECRET=...
GMAIL_REFRESH_TOKEN=...
PASSWORD_RESET_BASE_URL=https://your-domain.example/reset-password
```

> **Do not deploy or restart production until you have reviewed and approved
> these changes.** Update `/etc/homeautomation.env` manually — it is not
> modified by this migration.

---

## 7. Verify the Setup

1. Run the backend locally with `SPRING_PROFILES_ACTIVE=local` and
   `GMAIL_API_ENABLED=true`.
2. Trigger a password reset via `/api/auth/forgot-password`.
3. Check that the email arrives at `abhinav101010yadav@gmail.com` (or the
   configured sender/recipient).
4. Confirm no SMTP errors appear in logs — only Gmail API / HTTPS calls.

---

## 8. Security Notes

- **Never** commit `.env`, `/etc/homeautomation.env`, or any file containing
  `GMAIL_CLIENT_SECRET` or `GMAIL_REFRESH_TOKEN` to version control.
- The refresh token grants ongoing access to send email as the sender address.
  Treat it like a password.
- The backend never logs access tokens, refresh tokens, or reset URLs.
- If a refresh token is compromised, revoke it in Google Cloud Console
  (APIs & Services → Credentials → OAuth 2.0 → revoke) and generate a new one.
