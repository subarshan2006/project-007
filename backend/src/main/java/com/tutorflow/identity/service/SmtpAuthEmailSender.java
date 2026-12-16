package com.tutorflow.identity.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import com.tutorflow.common.config.MailProperties;
import com.tutorflow.identity.domain.AuthTokenType;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * SMTP-backed {@link AuthEmailSender} using Spring's {@link JavaMailSender} when
 * {@code tutorflow.mail.enabled=true}. Raw tokens are never logged.
 */
@Component
public class SmtpAuthEmailSender implements AuthEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpAuthEmailSender.class);

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final MailProperties mailProperties;

    public SmtpAuthEmailSender(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            MailProperties mailProperties
    ) {
        this.mailSenderProvider = mailSenderProvider;
        this.mailProperties = mailProperties;
    }

    @Override
    public void sendAuthEmail(AuthEmailMessage message) {
        if (!mailProperties.enabled()) {
            log.debug("Auth email delivery disabled (tutorflow.mail.enabled=false) for type={} email={}",
                    message.tokenType(), message.toEmail());
            return;
        }

        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            throw new IllegalStateException("JavaMailSender bean is unavailable while tutorflow.mail.enabled=true.");
        }

        String baseUrl = mailProperties.frontendBaseUrl().replaceAll("/+$", "");
        String encodedToken = URLEncoder.encode(message.rawToken(), StandardCharsets.UTF_8);
        boolean isActivation = message.tokenType() == AuthTokenType.EMAIL_ACTIVATION;
        String actionParam = isActivation ? "activate" : "reset";
        String actionUrl = baseUrl + "/?authAction=" + actionParam + "&token=" + encodedToken;
        String subject = isActivation
                ? "Activate your TutorFlow centre account (" + message.tenantCode() + ")"
                : "Reset your TutorFlow password (" + message.tenantCode() + ")";

        String body = isActivation
                ? """
                  Welcome to TutorFlow!

                  Your tuition centre code is: %s

                  Activate your account using the link below (expires at %s UTC):
                  %s

                  Or enter your activation token directly in the TutorFlow activation form.
                  If you did not register this centre, please ignore this email.
                  """.formatted(message.tenantCode(), message.expiresAt(), actionUrl)
                : """
                  A password reset was requested for your TutorFlow account (centre code: %s).

                  Reset your password using the link below (expires at %s UTC):
                  %s

                  If you did not request a password reset, please ignore this email.
                  """.formatted(message.tenantCode(), message.expiresAt(), actionUrl);

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, false, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(mailProperties.fromAddress(), mailProperties.fromName()));
            helper.setTo(message.toEmail());
            helper.setSubject(subject);
            helper.setText(body, false);
            mailSender.send(mimeMessage);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed sending auth email via SMTP: " + ex.getMessage(), ex);
        }
    }
}
