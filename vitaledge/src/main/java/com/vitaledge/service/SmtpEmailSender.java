package com.vitaledge.service;

import com.vitaledge.common.exception.ApiException;
import com.vitaledge.config.ApplicationProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * D-21: real SMTP delivery through spring-boot-starter-mail. Host/port come from
 * {@code spring.mail.*} (env SMTP_HOST/SMTP_PORT); the sender identity and the
 * verification link base come from {@code vitaledge.mail.*}.
 *
 * <p>Any transport failure is wrapped as 502 {@code EMAIL_DELIVERY_FAILED} so
 * {@code AuthService.register} can roll the registration back - an account that
 * can never receive its verification link must not be created.</p>
 */
@Component
public class SmtpEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailSender.class);

    private final JavaMailSender javaMailSender;
    private final ApplicationProperties properties;

    public SmtpEmailSender(JavaMailSender javaMailSender, ApplicationProperties properties) {
        this.javaMailSender = javaMailSender;
        this.properties = properties;
    }

    @Override
    public void send(String to, String subject, String body) {
        try {
            MimeMessage message = javaMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(properties.getMail().getFrom());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body);
            javaMailSender.send(message);
            log.info("Email delivered via SMTP: to={}, subject={}", to, subject);
        } catch (MailException | MessagingException e) {
            log.error("SMTP delivery failed for {}: {}", to, e.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "EMAIL_DELIVERY_FAILED",
                    "The verification email could not be sent. Please try again later.");
        }
    }
}
