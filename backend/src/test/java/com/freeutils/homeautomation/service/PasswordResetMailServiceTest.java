package com.freeutils.homeautomation.service;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link PasswordResetMailService}.
 * Never logs reset tokens, reset URLs, credentials or passwords.
 */
class PasswordResetMailServiceTest {

    private static final String FROM_ADDRESS = "noreply@example.com";
    private static final String FROM_NAME = "Home Automation";
    private static final String TO_EMAIL = "user@example.com";
    private static final String BASE_URL = "https://example.com/reset-password";
    private static final String RAW_TOKEN = "test-token-abc123";

    private JavaMailSender capturingSender(CapturedMessage captured) {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        Session session = Session.getDefaultInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        when(mailSender.createMimeMessage()).thenReturn(message);
        org.mockito.stubbing.Answer<Void> capture = inv -> {
            captured.message = inv.getArgument(0);
            return null;
        };
        org.mockito.Mockito.doAnswer(capture).when(mailSender).send(any(MimeMessage.class));
        return mailSender;
    }

    private PasswordResetMailService newService(boolean mailEnabled, ObjectProvider<JavaMailSender> provider) {
        return new PasswordResetMailService(
                provider, FROM_ADDRESS, FROM_NAME, BASE_URL, mailEnabled);
    }

    @Test
    void sendPasswordResetEmailPopulatesMultipartAlternativeContent() throws Exception {
        CapturedMessage captured = new CapturedMessage();
        JavaMailSender mailSender = capturingSender(captured);
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);

        PasswordResetMailService service = newService(true, provider);
        service.sendPasswordResetEmail(TO_EMAIL, RAW_TOKEN);

        verify(mailSender).createMimeMessage();
        verify(mailSender).send(any(MimeMessage.class));

        MimeMessage message = captured.message;
        assertNotNull(message);

        Object content = message.getContent();
        assertTrue(content instanceof jakarta.mail.Multipart,
                "Expected Multipart content (multipart mode engaged), got: "
                        + (content == null ? null : content.getClass().getName()));

        jakarta.mail.Multipart multipart = (jakarta.mail.Multipart) content;
        // Collect all leaf String parts across the multipart tree (mixed > alternative > plain+html).
        java.util.List<String> leafTexts = new java.util.ArrayList<>();
        collectLeafTexts(multipart, leafTexts);
        assertTrue(leafTexts.size() >= 2,
                "Expected at least 2 leaf text parts (plain + html), got: " + leafTexts.size());

        String allText = String.join("\n", leafTexts);
        assertTrue(allText.contains("Reset"), "Email content missing reset language");
        assertTrue(allText.contains("Reset Password"), "Email missing reset button");
        assertTrue(allText.contains(BASE_URL), "Reset link base URL missing from email content");
        assertTrue(leafTexts.stream().anyMatch(t -> t.contains("<html") || t.contains("<a href")),
                "Expected an HTML part in the email");
    }

    private static void collectLeafTexts(jakarta.mail.Multipart multipart,
                                         java.util.List<String> out) {
        try {
            for (int i = 0; i < multipart.getCount(); i++) {
                Object partContent = multipart.getBodyPart(i).getContent();
                if (partContent instanceof jakarta.mail.Multipart) {
                    collectLeafTexts((jakarta.mail.Multipart) partContent, out);
                } else if (partContent instanceof String) {
                    out.add((String) partContent);
                }
            }
        } catch (Exception ignored) {
            // Swallow parsing exceptions from individual parts; continue collecting.
        }
    }

    @Test
    void disabledMailThrowsWithoutSending() {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        PasswordResetMailService service = newService(false, provider);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.sendPasswordResetEmail(TO_EMAIL, RAW_TOKEN));
        assertEquals("Password reset email delivery is not configured", ex.getMessage());
    }

    @Test
    void missingSenderThrowsWithoutSending() {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        PasswordResetMailService service = new PasswordResetMailService(
                provider, "", FROM_NAME, BASE_URL, true);

        assertThrows(IllegalStateException.class,
                () -> service.sendPasswordResetEmail(TO_EMAIL, RAW_TOKEN));
    }

    @Test
    void missingBaseUrlThrowsWithoutSending() {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        PasswordResetMailService service = new PasswordResetMailService(
                provider, FROM_ADDRESS, FROM_NAME, "", true);

        assertThrows(IllegalStateException.class,
                () -> service.sendPasswordResetEmail(TO_EMAIL, RAW_TOKEN));
    }

    @Test
    void smtpFailurePreservesOriginalExceptionCause() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        Session session = Session.getDefaultInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        when(mailSender.createMimeMessage()).thenReturn(message);
        MailSendException smtpError = new MailSendException("connection refused");
        org.mockito.Mockito.doThrow(smtpError).when(mailSender).send(any(MimeMessage.class));

        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);

        PasswordResetMailService service = newService(true, provider);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.sendPasswordResetEmail(TO_EMAIL, RAW_TOKEN));

        // Cause preserved for diagnosis; message does not include token/link/credentials.
        assertEquals("Unable to send password reset email", ex.getMessage());
        assertSame(smtpError, ex.getCause());
        assertTrue(ex.getCause() instanceof MailSendException);
    }


    @Test
    void buildResetLinkIncludesEncodedToken() {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        PasswordResetMailService service = new PasswordResetMailService(
                provider, FROM_ADDRESS, FROM_NAME, BASE_URL, true);

        String link = service.buildResetLink(RAW_TOKEN);
        assertNotNull(link);
        assertTrue(link.contains(BASE_URL));
        assertTrue(link.contains("token="));
        assertTrue(link.contains(RAW_TOKEN));
    }

    @Test
    void multipartModeSupportsAlternativeContent() throws Exception {
        // Directly verify MimeMessageHelper supports setText(plain, html) in multipart mode.
        Session session = Session.getDefaultInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
        assertNotNull(helper);
        assertDoesNotThrow(() -> helper.setText("plain body", "<html><body>html body</body></html>"));
    }

    private static final class CapturedMessage {
        MimeMessage message;
    }
}
