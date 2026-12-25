package com.freeutils.homeautomation.service;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
public class PasswordResetMailService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailService.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String fromName;
    private final String resetBaseUrl;
    private final boolean mailEnabled;

    public PasswordResetMailService(ObjectProvider<JavaMailSender> mailSenderProvider,
                                    @Value("${app.mail.from-address:}") String fromAddress,
                                    @Value("${app.mail.from-name:Home Automation}") String fromName,
                                    @Value("${app.password-reset.base-url:}") String resetBaseUrl,
                                    @Value("${app.mail.enabled:false}") boolean mailEnabled) {
        this.mailSender = mailSenderProvider.getIfAvailable();
        this.fromAddress = fromAddress == null ? "" : fromAddress.trim();
        this.fromName = fromName == null ? "Home Automation" : fromName.trim();
        this.resetBaseUrl = resetBaseUrl == null ? "" : resetBaseUrl.trim();
        this.mailEnabled = mailEnabled;
    }

    public void sendPasswordResetEmail(String toEmail, String rawToken) {
        if (!mailEnabled) {
            throw new IllegalStateException("Password reset email delivery is not configured");
        }
        if (mailSender == null) {
            throw new IllegalStateException("Mail sender is not configured");
        }
        if (fromAddress.isBlank()) {
            throw new IllegalStateException("Password reset sender is not configured");
        }
        if (resetBaseUrl.isBlank()) {
            throw new IllegalStateException("Password reset URL is not configured");
        }

        String link = buildResetLink(rawToken);
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_NO, StandardCharsets.UTF_8.name());
            helper.setFrom(fromAddress, fromName);
            helper.setTo(toEmail);
            helper.setSubject("Reset your Home Automation password");
            helper.setText(buildPlainText(link), buildHtml(link));
            mailSender.send(message);
            log.info("Password reset email dispatched to a registered address");
        } catch (Exception e) {
            // Never include the token or reset link in logs. Log full exception for diagnosis.
            log.warn("Failed to dispatch password reset email: {}", e.getClass().getName(), e);
            throw new IllegalStateException("Unable to send password reset email", e);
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
}
