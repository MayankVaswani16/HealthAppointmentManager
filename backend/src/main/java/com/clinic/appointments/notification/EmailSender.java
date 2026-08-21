package com.clinic.appointments.notification;

import com.clinic.appointments.config.AppProperties;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.exceptions.TemplateInputException;

import java.io.UnsupportedEncodingException;
import java.util.Map;

/**
 * Renders and sends one email.
 *
 * <p>Called only from {@link OutboxDispatcher}, never from a business
 * transaction. Like {@link com.clinic.appointments.llm.LlmClient}, its second
 * job is classifying failure so the dispatcher knows whether a retry could
 * possibly help:
 *
 * <ul>
 *   <li><b>Retryable</b> — connection refused, timeout, greylisting, 4xx SMTP
 *       deferrals. The mail server may simply be down.</li>
 *   <li><b>Permanent</b> — a missing template or a malformed address. Retrying
 *       these four more times just delays the inevitable and hides a real bug
 *       behind a slow-burning queue.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailSender {

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final AppProperties appProperties;

    /**
     * @throws PermanentDeliveryException when retrying cannot possibly succeed
     */
    public void send(OutboxEntry entry) {
        NotificationTemplate template;
        try {
            template = NotificationTemplate.fromKey(entry.getTemplateKey());
        } catch (IllegalArgumentException ex) {
            throw new PermanentDeliveryException(
                    "Unknown template key: " + entry.getTemplateKey(), ex);
        }

        String html = render(template, entry.getPayload());

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(appProperties.notifications().fromAddress(),
                    appProperties.notifications().fromName());
            helper.setTo(entry.getRecipient());
            helper.setSubject(entry.getSubject() == null
                    ? template.defaultSubject() : entry.getSubject());
            helper.setText(html, true);

            mailSender.send(message);
            log.debug("Sent {} to {}", template.key(), entry.getRecipient());

        } catch (MailParseException | UnsupportedEncodingException ex) {
            throw new PermanentDeliveryException("Message could not be built: " + ex.getMessage(), ex);

        } catch (MailAuthenticationException ex) {
            // Bad SMTP credentials. Loud, because no amount of retrying fixes it.
            log.error("SMTP authentication failed - check mail credentials");
            throw new PermanentDeliveryException("SMTP authentication failed", ex);

        } catch (MailSendException ex) {
            // Covers connection refused, timeouts and transient SMTP deferrals.
            throw new TransientDeliveryException("SMTP send failed: " + ex.getMessage(), ex);

        } catch (Exception ex) {
            throw new TransientDeliveryException("Unexpected mail failure: " + ex.getMessage(), ex);
        }
    }

    private String render(NotificationTemplate template, Map<String, Object> payload) {
        Context context = new Context();
        if (payload != null) {
            payload.forEach(context::setVariable);
        }
        context.setVariable("clinicName", appProperties.notifications().fromName());
        context.setVariable("frontendUrl", appProperties.frontendUrl());

        try {
            return templateEngine.process("email/" + template.key(), context);
        } catch (TemplateInputException ex) {
            // The template file is missing from the jar. A deployment problem,
            // not a transient one.
            throw new PermanentDeliveryException(
                    "Missing email template: email/" + template.key(), ex);
        } catch (Exception ex) {
            throw new PermanentDeliveryException(
                    "Template rendering failed for " + template.key(), ex);
        }
    }

    /** Worth another attempt. */
    public static class TransientDeliveryException extends RuntimeException {
        public TransientDeliveryException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Retrying cannot help; fail fast to DEAD so a human sees it. */
    public static class PermanentDeliveryException extends RuntimeException {
        public PermanentDeliveryException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
