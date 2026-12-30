<?php
/**
 * SmartGhar (HomeAutomationESP) - Public self-service account deletion page.
 *
 * Upload this single file to the document root of https://privacypolicies.freeutils.store
 * as delete-account.php. No secrets are embedded here: only public HTTPS URLs.
 *
 * Flow (credentials and JWT stay in browser memory only, never stored or sent to Hostinger):
 *   1. POST {API_BASE}/api/auth/login  {"phone": "<phone or email>", "password": "<password>"}
 *   2. DELETE {API_BASE}/api/auth/account  Authorization: Bearer <JWT>
 *                                          {"password": "<password>"}
 * The backend derives the user strictly from the authenticated JWT, never from client input.
 */

declare(strict_types=1);

// Public configuration - adjust only if the deployed URLs change.
$apiBaseUrl       = rtrim('https://homeautomationesp.freeutils.store', '/');
$homeUrl          = 'https://privacypolicies.freeutils.store/';
$privacyPolicyUrl = 'https://privacypolicies.freeutils.store/privacy-policy.php';

$cspNonce = bin2hex(random_bytes(16));
$proto    = strtolower($_SERVER['HTTP_X_FORWARDED_PROTO'] ?? '');
$isHttps  = ((!empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off') || $proto === 'https');
$host     = strtolower($_SERVER['HTTP_HOST'] ?? '');
$isLocal  = in_array(explode(':', $host)[0], ['localhost', '127.0.0.1'], true);
$allowFlow = $isHttps || $isLocal;

header('Content-Type: text/html; charset=UTF-8');
header('Cache-Control: no-store, no-cache, must-revalidate, max-age=0');
header('Pragma: no-cache');
header('Expires: 0');
header('X-Content-Type-Options: nosniff');
header('Referrer-Policy: no-referrer');
header('X-Frame-Options: DENY');
header('Permissions-Policy: camera=(), microphone=(), geolocation=()');
if ($isHttps) {
    header('Strict-Transport-Security: max-age=31536000; includeSubDomains');
}
header("Content-Security-Policy: default-src 'self'; "
    . "script-src 'nonce-{$cspNonce}'; "
    . "style-src 'self' 'unsafe-inline'; "
    . "img-src 'self' data:; "
    . "connect-src {$apiBaseUrl}; "
    . "form-action 'none'; base-uri 'none'; frame-ancestors 'none'; object-src 'none'");

$jsConfig = json_encode(
    [
        'apiBase' => rtrim($apiBaseUrl, '/'),
        'homeUrl' => $homeUrl,
        'allowFlow' => $allowFlow
    ],
    JSON_HEX_TAG | JSON_HEX_AMP | JSON_HEX_APOS | JSON_HEX_QUOT
);
$escHome = htmlspecialchars($homeUrl, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
$escPolicy = htmlspecialchars($privacyPolicyUrl, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
$escNonce = htmlspecialchars($cspNonce, ENT_QUOTES, 'UTF-8');
?>
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="robots" content="noindex, nofollow">
  <meta name="referrer" content="no-referrer">
  <title>Delete Your Account | SmartGhar (HomeAutomationESP)</title>
  <style>
    :root {
      --bg: #f8fafc;
      --surface: #ffffff;
      --surface-alt: #f1f2f6;
      --text: #1a1a1e;
      --muted: #5a5a63;
      --border: #e6e7eb;
      --brand: #8b5cf6;
      --brand-soft: #ede9fe;
      --danger: #c62828;
      --danger-hover: #a61e1e;
      --danger-soft: #fef2f2;
      --danger-border: #f3c6c6;
      --ok: #1b5e20;
      --ok-soft: #eaf6ec;
      --focus: #6d28d9;
    }
    * { box-sizing: border-box; }
    html, body { margin: 0; padding: 0; }
    body {
      min-height: 100vh;
      background: var(--bg);
      color: var(--text);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;
      line-height: 1.55;
      -webkit-font-smoothing: antialiased;
      display: flex;
      flex-direction: column;
    }
    .topbar {
      background: var(--surface);
      border-bottom: 1px solid var(--border);
    }
    .topbar-inner, main, footer {
      width: 100%;
      max-width: 680px;
      margin: 0 auto;
      padding: 16px 20px;
    }
    .topbar-inner {
      display: flex;
      align-items: center;
      gap: 12px;
      padding-top: 14px;
      padding-bottom: 14px;
    }
    .brand-mark {
      width: 40px;
      height: 40px;
      flex: 0 0 40px;
      border-radius: 12px;
      background: linear-gradient(135deg, #a78bfa, #7c3aed);
      display: grid;
      place-items: center;
      box-shadow: 0 2px 8px rgba(124, 58, 237, .18);
    }
    .brand-name { font-size: 1.08rem; font-weight: 700; letter-spacing: -.01em; }
    .brand-sub { font-size: .78rem; color: var(--muted); }
    main { flex: 1; padding-top: 28px; padding-bottom: 24px; }
    .card {
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 24px;
      box-shadow: 0 4px 20px rgba(26, 26, 30, .04);
    }
    h1 { margin: 0 0 10px; font-size: 1.55rem; letter-spacing: -.02em; }
    .lead { margin: 0 0 18px; color: var(--muted); font-size: .95rem; }
    .warning {
      background: var(--danger-soft);
      border: 1px solid var(--danger-border);
      border-radius: 12px;
      padding: 14px 16px;
      margin-bottom: 20px;
      color: #6b1d1d;
      font-size: .9rem;
    }
    .warning strong { display: block; color: var(--danger); margin-bottom: 4px; }
    .warning ul { margin: 8px 0 0; padding-left: 20px; }
    .warning li { margin: 2px 0; }
    .field { margin-bottom: 16px; }
    label { display: block; font-weight: 600; font-size: .9rem; margin-bottom: 6px; }
    .input-row { display: flex; gap: 8px; }
    input[type="text"], input[type="password"] {
      width: 100%;
      min-width: 0;
      padding: 12px 14px;
      border: 1px solid #d3d5dd;
      border-radius: 10px;
      font: inherit;
      font-size: 1rem;
      background: #fff;
      color: var(--text);
      transition: border-color .15s, box-shadow .15s;
    }
    input:focus-visible, button:focus-visible, a:focus-visible {
      outline: 2px solid var(--focus);
      outline-offset: 2px;
    }
    input[aria-invalid="true"] { border-color: var(--danger); }
    .toggle-btn {
      flex: 0 0 auto;
      padding: 0 14px;
      border: 1px solid #d3d5dd;
      border-radius: 10px;
      background: var(--surface-alt);
      color: var(--text);
      font: inherit;
      font-size: .88rem;
      font-weight: 600;
      cursor: pointer;
    }
    .toggle-btn:hover { background: #e6e7eb; }
    .hint { color: var(--muted); font-size: .82rem; margin-top: 5px; }
    .alert {
      display: none;
      border-radius: 10px;
      padding: 12px 14px;
      margin-bottom: 16px;
      font-size: .9rem;
    }
    .alert.visible { display: block; }
    .alert.error { background: var(--danger-soft); border: 1px solid var(--danger-border); color: #7f1d1d; }
    .alert.success { background: var(--ok-soft); border: 1px solid #b7dfbd; color: var(--ok); }
    .alert h2 { margin: 0 0 6px; font-size: 1rem; }
    .alert p { margin: 6px 0 0; }
    .alert ol { margin: 8px 0 0; padding-left: 20px; }
    .btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 8px;
      width: 100%;
      padding: 13px 18px;
      border-radius: 10px;
      border: 1px solid transparent;
      font: inherit;
      font-size: 1rem;
      font-weight: 650;
      cursor: pointer;
      text-decoration: none;
      transition: background-color .15s, opacity .15s;
    }
    .btn-danger { background: var(--danger); color: #fff; }
    .btn-danger:hover:not(:disabled) { background: var(--danger-hover); }
    .btn-secondary { background: var(--surface-alt); color: var(--text); border-color: var(--border); }
    .btn-secondary:hover { background: #e6e7eb; }
    .btn:disabled { opacity: .6; cursor: not-allowed; }
    .footnote { color: var(--muted); font-size: .82rem; margin: 12px 0 0; }
    footer {
      border-top: 1px solid var(--border);
      padding-top: 16px;
      padding-bottom: 24px;
      display: flex;
      flex-wrap: wrap;
      gap: 10px 22px;
      align-items: center;
      justify-content: space-between;
      font-size: .88rem;
      color: var(--muted);
    }
    footer nav { display: flex; gap: 18px; }
    a { color: var(--brand); text-decoration: none; }
    a:hover { text-decoration: underline; }
    dialog {
      width: min(440px, calc(100vw - 32px));
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 22px;
      box-shadow: 0 16px 48px rgba(0, 0, 0, .22);
      color: var(--text);
      background: var(--surface);
    }
    dialog::backdrop { background: rgba(15, 15, 20, .55); }
    dialog h2 { margin: 0 0 8px; font-size: 1.15rem; color: var(--danger); }
    dialog p { margin: 0 0 16px; color: var(--muted); font-size: .92rem; }
    .dialog-actions { display: flex; flex-direction: column; gap: 10px; }
    [hidden] { display: none !important; }
    @media (max-width: 480px) {
      main { padding: 18px 14px; }
      .topbar-inner, footer { padding-left: 14px; padding-right: 14px; }
      .card { padding: 18px; }
      h1 { font-size: 1.35rem; }
    }
    @media (prefers-reduced-motion: reduce) {
      * { transition: none !important; }
    }
  </style>
</head>
<body>
  <header class="topbar">
    <div class="topbar-inner">
      <div class="brand-mark" aria-hidden="true">
        <svg width="24" height="24" viewBox="0 0 24 24" fill="none" xmlns="http://www.w3.org/2000/svg">
          <path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5.5v-6h-5v6H4a1 1 0 0 1-1-1v-9.5Z"
                stroke="#fff" stroke-width="1.8" stroke-linejoin="round"/>
          <path d="M13 8.5 9.5 13H12l-1 4 3.5-4.5H12l1-4Z" fill="#fff"/>
        </svg>
      </div>
      <div>
        <div class="brand-name">SmartGhar</div>
        <div class="brand-sub">HomeAutomationESP</div>
      </div>
    </div>
  </header>

  <main>
    <div class="card">
      <h1>Delete Your Account</h1>
      <p class="lead">Permanently remove your SmartGhar (HomeAutomationESP) account and the data associated with it.</p>

      <div class="warning" role="note">
        <strong>This action is permanent and cannot be undone</strong>
        Once confirmed by the server, the following are deleted:
        <ul>
          <li>Your account profile and login credentials</li>
          <li>Devices you own, including stored Wi-Fi settings and device key hashes</li>
          <li>Schedules, schedule-device links, and schedule execution history</li>
          <li>Password reset tokens and active device connections</li>
        </ul>
        You will no longer be able to sign in or control those devices with this account.
      </div>

      <div id="httpsNotice" class="alert error" role="alert" hidden>
        <h2>HTTPS required</h2>
        <p>This page must be opened over HTTPS before you can delete an account. Your credentials are never sent over an unencrypted connection.</p>
      </div>

      <div id="result" class="alert" role="status" aria-live="polite"></div>

      <form id="deleteForm" novalidate autocomplete="off" action="">
        <div class="field">
          <label for="identifier">Registered phone number or email</label>
          <input id="identifier" name="identifier" type="text" autocomplete="off" spellcheck="false"
                 autocapitalize="off" placeholder="e.g. 9876543210 or you@example.com" required>
        </div>
        <div class="field">
          <label for="password">Current password</label>
          <div class="input-row">
            <input id="password" name="password" type="password" autocomplete="off" spellcheck="false"
                   data-lpignore="true" placeholder="Enter your current password" required>
            <button id="togglePassword" class="toggle-btn" type="button" aria-controls="password" aria-pressed="false">Show</button>
          </div>
          <div class="hint">Your password is used to verify ownership and is never saved by this page.</div>
        </div>
        <div id="formError" class="alert error" role="alert"></div>
        <button id="submitBtn" class="btn btn-danger" type="submit">Delete My Account</button>
        <p class="footnote">You will be asked to confirm before anything is submitted.</p>
      </form>
    </div>
  </main>

  <footer>
    <div>SmartGhar &middot; HomeAutomationESP</div>
    <nav aria-label="Footer links">
      <a href="<?= $escPolicy ?>">Privacy Policy</a>
      <a href="<?= $escHome ?>">Home</a>
    </nav>
  </footer>

  <dialog id="confirmDialog" aria-labelledby="confirmTitle">
    <h2 id="confirmTitle">Permanently delete your account?</h2>
    <p>This will immediately and irreversibly delete your account, devices, schedules, and related data on the server. This cannot be undone.</p>
    <div class="dialog-actions">
      <button id="confirmDelete" class="btn btn-danger" type="button">Yes, permanently delete my account</button>
      <button id="cancelDelete" class="btn btn-secondary" type="button">Cancel</button>
    </div>
  </dialog>

  <script nonce="<?= $escNonce ?>">
  (() => {
    'use strict';

    const CONFIG = <?= $jsConfig ?>;
    const form = document.getElementById('deleteForm');
    const identifierInput = document.getElementById('identifier');
    const passwordInput = document.getElementById('password');
    const togglePassword = document.getElementById('togglePassword');
    const submitBtn = document.getElementById('submitBtn');
    const formError = document.getElementById('formError');
    const result = document.getElementById('result');
    const httpsNotice = document.getElementById('httpsNotice');
    const dialog = document.getElementById('confirmDialog');
    const confirmBtn = document.getElementById('confirmDelete');
    const cancelBtn = document.getElementById('cancelDelete');

    // In-memory only. Never written to storage, cookies, URLs, or logs.
    let jwt = '';
    let currentPassword = '';
    let busy = false;

    const MSG = {
      https: 'This page must be opened over HTTPS to delete an account.',
      missingIdentifier: 'Please enter your registered phone number or email address.',
      missingPassword: 'Please enter your current password.',
      badCredentials: 'We could not verify your phone number/email and password. Check them and try again, or your account may already have been deleted.',
      tooMany: 'Too many attempts. Please wait a while before trying again.',
      loginUnavailable: 'We could not reach the SmartGhar server to verify your credentials. Your account has not been deleted.',
      unexpectedLogin: 'The server returned an unexpected response while signing in. Your account has not been deleted.',
      deleteRejected: 'The server rejected the deletion request. Your current password may not match, or your session is no longer valid. Nothing was deleted.',
      sessionExpired: 'Your sign-in session expired or is no longer valid, so the deletion was not performed. Please try again.',
      forbidden: 'This deletion request was not allowed. Nothing was deleted.',
      ambiguous: 'The deletion status is not confirmed. Your account may or may not have been deleted. Please do not submit again immediately: wait a few minutes and try signing in to SmartGhar. If sign-in still works, the deletion did not complete and you can retry. If sign-in no longer works, the deletion succeeded and no further action is needed. If you are unsure, contact support.',
      successTitle: 'Your HomeAutomationESP account has been permanently deleted.',
      successBody: 'You can no longer sign in to SmartGhar with this account, and your devices, schedules, and associated server-side data have been removed.'
    };

    function showAlert(el, kind, title, extraHtml) {
      el.className = 'alert visible ' + kind;
      el.textContent = '';
      const h = document.createElement('h2');
      h.textContent = title;
      el.appendChild(h);
      if (extraHtml) {
        const p = document.createElement('p');
        p.textContent = extraHtml;
        el.appendChild(p);
      }
    }

    function clearMessages() {
      formError.className = 'alert';
      formError.textContent = '';
      result.className = 'alert';
      result.textContent = '';
      identifierInput.removeAttribute('aria-invalid');
      passwordInput.removeAttribute('aria-invalid');
    }

    function clearSecrets(clearIdentifier) {
      jwt = '';
      currentPassword = '';
      passwordInput.value = '';
      if (clearIdentifier) identifierInput.value = '';
    }

    function setBusy(state) {
      busy = state;
      submitBtn.disabled = state;
      submitBtn.setAttribute('aria-busy', state ? 'true' : 'false');
      submitBtn.textContent = state ? 'Processing…' : 'Delete My Account';
    }

    function openDialog() {
      if (typeof dialog.showModal === 'function') {
        dialog.showModal();
      } else {
        dialog.setAttribute('open', '');
      }
      confirmBtn.focus();
    }

    function closeDialog() {
      if (typeof dialog.close === 'function') dialog.close();
      else dialog.removeAttribute('open');
    }

    async function requestJson(path, options) {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 15000);
      try {
        const response = await fetch(CONFIG.apiBase + path, Object.assign({
          method: 'GET',
          mode: 'cors',
          credentials: 'omit',
          redirect: 'error',
          cache: 'no-store',
          referrerPolicy: 'no-referrer',
          headers: { 'Accept': 'application/json' },
          signal: controller.signal
        }, options));
        let data = null;
        let parsed = false;
        try {
          data = await response.json();
          parsed = true;
        } catch (_) {
          // Non-JSON response (e.g. HTML error page from proxy).
        }
        return { ok: response.ok, status: response.status, data, parsed, transportError: false };
      } catch (_) {
        // Network error, CORS block, or timeout - never log or expose raw error details.
        return { ok: false, status: 0, data: null, parsed: false, transportError: true };
      } finally {
        clearTimeout(timer);
      }
    }

    function showSuccess() {
      showAlert(result, 'success', MSG.successTitle, MSG.successBody);
      const homeLink = document.createElement('a');
      homeLink.href = CONFIG.homeUrl;
      homeLink.textContent = 'Return Home';
      homeLink.style.display = 'inline-block';
      homeLink.style.marginTop = '12px';
      homeLink.style.fontWeight = '600';
      result.appendChild(homeLink);
      form.hidden = true;
      clearSecrets(true);
    }

    function showError(title, detail, clearIdentifier) {
      showAlert(result, 'error', title, detail);
      clearSecrets(!!clearIdentifier);
    }

    async function performDeletion() {
      const identifier = identifierInput.value.trim();
      currentPassword = passwordInput.value;
      setBusy(true);
      clearMessages();

      try {
        const login = await requestJson('/api/auth/login', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
          body: JSON.stringify({ phone: identifier, password: currentPassword })
        });

        if (login.transportError) {
          showError('Could not reach the server', MSG.loginUnavailable, false);
          return;
        }
        if (login.status === 429) {
          showError('Too many attempts', MSG.tooMany, false);
          return;
        }
        if (login.status === 401) {
          showError('Verification failed', MSG.badCredentials, false);
          return;
        }
        if (!login.ok || !login.parsed || !login.data || login.data.success !== true
            || typeof login.data.data !== 'object' || login.data.data === null
            || typeof login.data.data.token !== 'string' || login.data.data.token.length === 0) {
          showError('Verification failed', login.ok ? MSG.unexpectedLogin : MSG.loginUnavailable, false);
          return;
        }

        jwt = login.data.data.token;

        const deletion = await requestJson('/api/auth/account', {
          method: 'DELETE',
          headers: {
            'Content-Type': 'application/json',
            'Accept': 'application/json',
            'Authorization': 'Bearer ' + jwt
          },
          body: JSON.stringify({ password: currentPassword })
        });

        // Success is shown only after an explicit backend confirmation.
        if (deletion.ok && deletion.parsed && deletion.data && deletion.data.success === true) {
          showSuccess();
          return;
        }

        if (deletion.status === 401) {
          showError('Session expired', MSG.sessionExpired, false);
        } else if (deletion.status === 429) {
          showError('Too many attempts', MSG.tooMany, false);
        } else if (deletion.status === 400) {
          showError('Deletion rejected', MSG.deleteRejected, false);
        } else if (deletion.status === 403) {
          showError('Deletion not allowed', MSG.forbidden, false);
        } else {
          // Network failure, timeout, CORS rejection, unexpected response, or 5xx:
          // deletion may have completed; never auto-retry and never show success.
          showError('Deletion status not confirmed', MSG.ambiguous, false);
        }
      } catch (_) {
        showError('Deletion status not confirmed', MSG.ambiguous, false);
      } finally {
        clearSecrets(false);
        setBusy(false);
      }
    }

    form.addEventListener('submit', (event) => {
      event.preventDefault();
      clearMessages();
      if (!CONFIG.allowFlow || location.protocol !== 'https:') {
        showAlert(formError, 'error', 'HTTPS required', MSG.https);
        return;
      }
      if (busy) return;
      const identifier = identifierInput.value.trim();
      if (!identifier) {
        showAlert(formError, 'error', 'Missing information', MSG.missingIdentifier);
        identifierInput.setAttribute('aria-invalid', 'true');
        identifierInput.focus();
        return;
      }
      if (!passwordInput.value) {
        showAlert(formError, 'error', 'Missing information', MSG.missingPassword);
        passwordInput.setAttribute('aria-invalid', 'true');
        passwordInput.focus();
        return;
      }
      openDialog();
    });

    togglePassword.addEventListener('click', () => {
      const reveal = passwordInput.type === 'password';
      passwordInput.type = reveal ? 'text' : 'password';
      togglePassword.textContent = reveal ? 'Hide' : 'Show';
      togglePassword.setAttribute('aria-pressed', reveal ? 'true' : 'false');
    });

    cancelBtn.addEventListener('click', closeDialog);
    confirmBtn.addEventListener('click', () => {
      closeDialog();
      performDeletion();
    });
    dialog.addEventListener('cancel', () => {
      // Escape key: close without submitting.
      clearSecrets(false);
    });

    if (!CONFIG.allowFlow || location.protocol !== 'https:') {
      httpsNotice.hidden = false;
      submitBtn.disabled = true;
    }
  })();
  </script>
</body>
</html>
