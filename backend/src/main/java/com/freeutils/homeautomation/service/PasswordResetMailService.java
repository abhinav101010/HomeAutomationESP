package com.freeutils.homeautomation.service;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Properties;

/**
 * Sends password-reset emails via the Google Gmail API over HTTPS.
 *
 * <p>This replaces the previous SMTP-based delivery. Outbound SMTP ports (25/465/587) are
 * blocked on the production host, so the Gmail API (HTTPS port 443) is used instead.
 *
 * <p>Authentication uses OAuth 2.0 with a refresh token (offline access). The service obtains
 * an access token from Google's OAuth2 token endpoint and automatically refreshes it when it
 * expires or when the Gmail API returns 401. No username/password or app password is ever used.
 *
 * <p>Never logs reset tokens, complete reset URLs, OAuth access/refresh tokens, or credentials.
 */
@Service
public class PasswordResetMailService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailService.class);

    private static final String GMAIL_API_SEND_URL =
            "https://gmail.googleapis.com/gmail/v1/users/me/messages/send";
    private static final String OAUTH2_TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String APPLICATION_NAME = "HomeAutomation";
    private static final String GRANT_TYPE_REFRESH_TOKEN = "refresh_token";

    private final String fromAddress;
    private final String fromName;
    private final String resetBaseUrl;
    private final boolean mailEnabled;

    // OAuth2 credentials (from env vars). Never logged.
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;

    // Cached access token and its expiry. Accessed under synchronization.
    private volatile String accessToken;
    private volatile long accessTokenExpiresAtEpochMs;

    HttpClient httpClient;

    /**
     * Spring-managed constructor. Credentials come exclusively from Spring {@value} properties
     * (environment variables). When {@code mailEnabled} is false, no Gmail API client is needed.
     */
    @Autowired
    public PasswordResetMailService(
            @Value("${app.gmail.api.enabled:false}") boolean mailEnabled,
            @Value("${app.gmail.sender-address:}") String fromAddress,
            @Value("${app.gmail.sender-name:Home Automation}") String fromName,
            @Value("${app.password-reset.base-url:}") String resetBaseUrl,
            @Value("${app.gmail.client-id:}") String clientId,
            @Value("${app.gmail.client-secret:}") String clientSecret,
            @Value("${app.gmail.refresh-token:}") String refreshToken) {
        this(mailEnabled, fromAddress, fromName, resetBaseUrl, clientId, clientSecret,
                refreshToken, HttpClient.newBuilder()
                        .connectTimeout(java.time.Duration.ofSeconds(10))
                        .build());
    }

    /**
     * Package-private constructor for testing: injects a mock {@link HttpClient} directly.
     */
    PasswordResetMailService(boolean mailEnabled, String fromAddress, String fromName,
                             String resetBaseUrl, String clientId, String clientSecret,
                             String refreshToken, HttpClient httpClient) {
        this.fromAddress = fromAddress == null ? "" : fromAddress.trim();
        this.fromName = fromName == null ? "Home Automation" : fromName.trim();
        this.resetBaseUrl = resetBaseUrl == null ? "" : resetBaseUrl.trim();
        this.mailEnabled = mailEnabled;
        this.clientId = clientId == null ? "" : clientId.trim();
        this.clientSecret = clientSecret == null ? "" : clientSecret.trim();
        this.refreshToken = refreshToken == null ? "" : refreshToken.trim();
        this.httpClient = httpClient;

        if (mailEnabled && (clientId.isBlank() || clientSecret.isBlank() || refreshToken.isBlank())) {
            throw new IllegalStateException("Gmail API credentials are not configured");
        }
    }

    /**
     * Sends a password-reset email to {@code toEmail} containing a single-use reset link.
     *
     * @throws IllegalStateException if mail delivery is disabled, misconfigured, or the Gmail API
     *         call fails. The original exception is preserved as the cause for diagnosis but no
     *         sensitive data (token, link, credentials) is included in the message or logs.
     */
    public void sendPasswordResetEmail(String toEmail, String rawToken) {
        if (!mailEnabled) {
            throw new IllegalStateException("Password reset email delivery is not configured");
        }
        if (fromAddress.isBlank()) {
            throw new IllegalStateException("Password reset sender is not configured");
        }
        if (resetBaseUrl.isBlank()) {
            throw new IllegalStateException("Password reset URL is not configured");
        }

        String link = buildResetLink(rawToken);
        try {
            // Build the MIME message with plain-text and HTML alternatives.
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
            MimeMessageHelper helper = new MimeMessageHelper(message, true,
                    StandardCharsets.UTF_8.name());
            helper.setFrom(fromAddress, fromName);
            helper.setTo(toEmail);
            helper.setSubject("Reset your Home Automation password");
            helper.setText(buildPlainText(link), buildHtml(link));

            // Serialize the MIME message and Base64 URL-safe encode it for the Gmail API 'raw' field.
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            message.writeTo(baos);
            String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(baos.toByteArray());

            // Send via Gmail API (users.messages.send, userId=me).
            sendRawMessage(raw);

            log.info("Password reset email dispatched via Gmail API to a registered address");
        } catch (Exception e) {
            // Never include the token or reset link in logs. Log sanitized error for diagnosis.
            log.warn("Failed to dispatch password reset email via Gmail API: {}", sanitizeError(e));
            throw new IllegalStateException("Unable to send password reset email", e);
        }
    }

    /**
     * Sends a Base64URL-encoded raw MIME message via the Gmail API. Obtains a valid access
     * token (refreshing if needed), retries once with a fresh token if the API returns 401.
     */
    private void sendRawMessage(String raw) throws Exception {
        String token = getAccessToken();
        HttpResponse<String> response = sendMessageRaw(raw, token);

        if (response.statusCode() == 401) {
            // Access token may be expired, revoked, or lack required scopes.
            log.warn("Gmail API returned 401 authError for send; refreshing token and retrying: {}",
                    parseGoogleError(response.body()));
            token = refreshAccessToken(true);
            response = sendMessageRaw(raw, token);
        }

        if (response.statusCode() >= 400) {
            throw new IllegalStateException("Gmail API returned HTTP " + response.statusCode()
                    + ": " + parseGoogleError(response.body()));
        }
    }

    private HttpResponse<String> sendMessageRaw(String raw, String accessToken) throws Exception {
        String jsonBody = "{\"raw\":\"" + raw + "\"}";
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(GMAIL_API_SEND_URL))
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .timeout(java.time.Duration.ofSeconds(30))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Returns a valid access token, refreshing from the refresh token if expired or missing.
     * {@code forceRefresh} bypasses the cache and always obtains a new token.
     */
    private synchronized String getAccessToken() throws Exception {
        if (accessToken != null && System.currentTimeMillis() < accessTokenExpiresAtEpochMs - 60_000) {
            return accessToken;
        }
        return refreshAccessToken(false);
    }

    private synchronized String refreshAccessToken(boolean force) throws Exception {
        if (!force && accessToken != null && System.currentTimeMillis() < accessTokenExpiresAtEpochMs - 60_000) {
            return accessToken;
        }

        String form = "client_id=" + urlEncode(clientId)
                + "&client_secret=" + urlEncode(clientSecret)
                + "&refresh_token=" + urlEncode(refreshToken)
                + "&grant_type=" + urlEncode(GRANT_TYPE_REFRESH_TOKEN);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(OAUTH2_TOKEN_URL))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .timeout(java.time.Duration.ofSeconds(30))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 400) {
            throw new IllegalStateException("OAuth2 token refresh failed: HTTP "
                    + response.statusCode() + " " + parseGoogleError(response.body()));
        }

        String body = response.body();
        String newAccessToken = extractJsonField(body, "access_token");
        if (newAccessToken == null || newAccessToken.isBlank()) {
            // Do not log the token value or request body; just report the extraction failure.
            throw new IllegalStateException(
                    "OAuth2 token refresh did not return an access_token");
        }
        long expiresIn = extractExpiresIn(body);
        long now = System.currentTimeMillis();
        accessToken = newAccessToken;
        accessTokenExpiresAtEpochMs = now + (expiresIn * 1000L);

        log.info("OAuth2 access token refreshed (expires in {}s)", expiresIn);
        return newAccessToken;
    }

    // ------------------------------------------------------------------
    // JSON field extraction (minimal, no extra dependency)
    // ------------------------------------------------------------------

    private static String extractJsonField(String json, String field) {
        if (json == null) return null;
        // Use regex so \s* matches optional whitespace in the JSON (indexOf is literal only).
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + java.util.regex.Pattern.quote(field) + "\"\\s*:\\s*\"")
                .matcher(json);
        if (!m.find()) return null;
        int start = m.end();
        int end = json.indexOf('"', start);
        if (end < 0) return null;
        return json.substring(start, end);
    }

    private static long extractExpiresIn(String json) {
        if (json == null) return 3600L;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"expires_in\"\\s*:\\s*")
                .matcher(json);
        if (!m.find()) return 3600L;
        int start = m.end();
        int end = start;
        while (end < json.length() && Character.isDigit(json.charAt(end))) {
            end++;
        }
        if (end == start) return 3600L;
        try {
            return Long.parseLong(json.substring(start, end));
        } catch (NumberFormatException e) {
            return 3600L;
        }
    }

    public String buildResetLink(String rawToken) {
        String base = resetBaseUrl;
        String separator = base.contains("?") ? "&" : "?";
        return base + separator + "token=" + urlEncode(rawToken);
    }

    private static String urlEncode(String value) {
        try {
            return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
        } catch (Exception e) {
            throw new IllegalStateException("Unable to build password reset link");
        }
    }

    private String buildPlainText(String link) {
        return "We received a request to reset your Home Automation password.\n\n"
                + "Reset your password using this secure link (valid for 30 minutes):\n"
                + link + "\n\n"
                + "If you did not request this, you can ignore this email. Your password will not change.\n";
    }

    private String buildHtml(String link) {
        String safeLink = htmlEscape(link);
        return "<!doctype html><html><body style=\"margin:0;padding:0;background:#f6f7fb;font-family:Arial,sans-serif;color:#1f2937;\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"padding:24px 12px;\">"
                + "<tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:560px;background:#ffffff;border-radius:12px;padding:32px;border:1px solid #e5e7eb;\">"
                + "<tr><td>"
                + "<h2 style=\"margin:0 0 16px 0;font-size:22px;color:#111827;\">Reset your password</h2>"
                + "<p style=\"margin:0 0 16px 0;line-height:1.6;\">We received a request to reset your Home Automation password.</p>"
                + "<p style=\"margin:0 0 24px 0;line-height:1.6;\">This secure link expires in <strong>30 minutes</strong> and can be used only once.</p>"
                + "<p style=\"margin:0 0 24px 0;\">"
                + "<a href=\"" + safeLink + "\" style=\"display:inline-block;background:#2563eb;color:#ffffff;text-decoration:none;padding:12px 20px;border-radius:8px;font-weight:600;\">Reset Password</a>"
                + "</p>"
                + "<p style=\"margin:0 0 12px 0;line-height:1.6;font-size:14px;color:#4b5563;\">If the button does not work, copy and paste this link into your browser:</p>"
                + "<p style=\"margin:0 0 24px 0;word-break:break-word;font-size:13px;color:#2563eb;\">" + safeLink + "</p>"
                + "<p style=\"margin:0;line-height:1.6;font-size:14px;color:#4b5563;\">If you did not request a password reset, you can safely ignore this email. Your password will remain unchanged.</p>"
                + "</td></tr></table>"
                + "<p style=\"margin:16px 0 0 0;font-size:12px;color:#6b7280;\">Home Automation</p>"
                + "</td></tr></table></body></html>";
    }

    private static String htmlEscape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    /**
     * Produces a safe diagnostic string for a throwable. Includes the HTTP status code when
     * available. Truncates long messages. Never includes tokens, links, or credentials.
     */
    private static String sanitizeError(Throwable e) {
        StringBuilder sb = new StringBuilder(e.getClass().getName());
        if (e.getMessage() != null) {
            String msg = e.getMessage();
            if (msg.length() > 500) {
                msg = msg.substring(0, 500) + "...";
            }
            sb.append(" message=").append(msg);
        }
        return sb.toString();
    }

    private static String sanitizeResponseBody(String body) {
        if (body == null) return "";
        if (body.length() > 500) {
            body = body.substring(0, 500) + "...";
        }
        return body;
    }

    /**
     * Parses a Google API error JSON body and produces a compact diagnostic string containing
     * {@code error.status}, {@code error.message}, and each {@code error.errors[].reason}.
     * Never includes tokens, links, or credentials.
     */
    private static String parseGoogleError(String body) {
        if (body == null || body.isBlank()) return "empty response body";
        try {
            String errorStatus = extractJsonField(body, "status");
            String errorMsg = extractJsonField(body, "message");
            String reasons = extractErrorReasons(body);
            StringBuilder sb = new StringBuilder();
            if (errorStatus != null) sb.append("status=").append(errorStatus).append(" ");
            if (errorMsg != null) sb.append("message=").append(errorMsg).append(" ");
            if (!reasons.isBlank()) sb.append("reasons=[").append(reasons).append("] ");
            String result = sb.toString().trim();
            return result.isEmpty() ? sanitizeResponseBody(body) : result;
        } catch (Exception e) {
            return "non-JSON error response: " + sanitizeResponseBody(body);
        }
    }

    private static String extractErrorReasons(String body) {
        // Google errors: {"error":{"errors":[{"reason":"..."},...]}}
        // Use regex to match optional whitespace around the colon.
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"reason\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(body);
        StringBuilder sb = new StringBuilder();
        int count = 0;
        while (m.find() && count < 5) {
            if (sb.length() > 0) sb.append(",");
            sb.append(m.group(1));
            count++;
        }
        return sb.toString();
    }
}
