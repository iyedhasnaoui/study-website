package com.studywebsite.service.auth;

import java.net.URI;
import java.util.Set;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class VerificationMailer {
    private static final Logger LOG = LoggerFactory.getLogger(VerificationMailer.class);
    private final JavaMailSender mail;
    private final Executor executor;
    private final VerificationOutbox outbox;
    private final String baseUrl;
    private final String from;

    public VerificationMailer(JavaMailSender mail, VerificationOutbox outbox, @Qualifier("verificationMailExecutor") Executor executor,
            @Value("${app.auth.public-base-url:http://127.0.0.1:5173}") String baseUrl,
            @Value("${app.auth.mail-from:no-reply@example.invalid}") String from) {
        URI uri;
        try { uri = URI.create(baseUrl); }
        catch (IllegalArgumentException exception) { throw new IllegalArgumentException("Invalid verification public base URL"); }
        boolean local = Set.of("localhost", "127.0.0.1", "[::1]", "::1").contains(uri.getHost() == null ? "" : uri.getHost());
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null
                || !("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()) && local)) {
            throw new IllegalArgumentException("Verification public base URL must use HTTPS (HTTP is allowed only on loopback)");
        }
        this.mail = mail;
        this.outbox = outbox;
        this.executor = executor;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.from = from;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void deliver(VerificationMailRequested event) {
        submit(EmailVerificationService.hash(event.token()));
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString="${app.auth.mail-retry-ms:30000}", initialDelayString="${app.auth.mail-retry-ms:30000}")
    public void retryPending() {
        for (String hash : outbox.due()) submit(hash);
    }

    private void submit(String hash) {
        try { executor.execute(() -> outbox.deliver(hash, this::send)); }
        catch (RuntimeException failure) { LOG.warn("Verification mail worker busy; durable outbox will retry"); }
    }

    private void send(VerificationMailRequested event) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from); message.setTo(event.email());
        message.setSubject("Verify your Ifriqiya Academic Circle email");
        message.setText("To finish registration, open this link and enter the password you chose when registering:\n\n"
                + baseUrl + "/#verify-email?token=" + event.token()
                + "\n\nThis link expires in 24 hours and can be used once. Opening it alone does not activate an account."
                + "\nIf you did not request registration, ignore this email. Never share the link or your password."
                + "\nIf you already have an account, this request will not change its password or roles.");
        mail.send(message);
    }
}
