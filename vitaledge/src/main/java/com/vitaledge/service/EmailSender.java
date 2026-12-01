package com.vitaledge.service;

/**
 * D-21: outbound email delivery abstraction. Production uses {@link SmtpEmailSender}
 * (real SMTP via spring-boot-starter-mail); the test suite registers a capturing
 * fake ({@code TestEmailConfig}) as {@code @Primary} so verification links can be
 * read without a mail server.
 */
public interface EmailSender {

    /**
     * Delivers a plain-text email.
     *
     * @throws com.vitaledge.common.exception.ApiException with status 502 and code
     *         {@code EMAIL_DELIVERY_FAILED} when delivery fails (callers roll back
     *         the surrounding transaction - no account without a way to verify it)
     */
    void send(String to, String subject, String body);
}
