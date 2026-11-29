package com.studywebsite.service.auth;

import com.studywebsite.dto.auth.*;
import com.studywebsite.model.*;
import com.studywebsite.repository.*;
import com.studywebsite.security.RequestLimits;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class EmailVerificationService {
    public static final String ACCEPTED_MESSAGE = "If these details can be used, a verification email will arrive shortly. Check your inbox, or sign in if you already have an account.";
    private final PendingRegistrationRepository registrations;
    private final UserRepository users;
    private final UserRoleRepository roles;
    private final PasswordEncoder encoder;
    private final ApplicationEventPublisher events;
    private final VerificationOutbox outbox;
    private final SecureRandom random = new SecureRandom();
    private final RequestLimits limits = new RequestLimits();

    @Transactional
    public RegisterResponse requestRegistration(RegisterRequest request) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = Instant.now();
        PendingRegistration pending = new PendingRegistration();
        pending.setEmail(request.email().strip().toLowerCase(Locale.ROOT));
        pending.setUsername(request.username().strip());
        pending.setPasswordHash(encoder.encode(request.password()));
        pending.setTokenHash(hash(token));
        pending.setCreatedAt(now);
        pending.setExpiresAt(now.plus(Duration.ofHours(24)));
        // Deliberately do not check account existence here. Every valid submission
        // performs the same hash, insert and post-commit email-delivery path.
        registrations.saveAndFlush(pending);
        outbox.enqueue(pending, token);
        events.publishEvent(new VerificationMailRequested(pending.getEmail(), token));
        return new RegisterResponse(ACCEPTED_MESSAGE);
    }

    @Transactional
    public VerifyEmailResponse verify(VerifyEmailRequest request) {
        String digest = hash(request.token());
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalidLink();
        }
        PendingRegistration pending = registrations.findByTokenHash(digest).orElseThrow(this::invalidLink);
        // Unknown random tokens must not fill the per-proof rate-limit map.
        limits.check("verify:" + digest, 10, Duration.ofMinutes(15));
        if (pending.getConsumedAt() != null || !pending.getExpiresAt().isAfter(Instant.now())
                || !encoder.matches(request.password(), pending.getPasswordHash())) {
            throw invalidLink();
        }

        // Only mailbox owners who also know the password chosen for this exact
        // registration reach these checks. Existing credentials/roles never change.
        pending.setConsumedAt(Instant.now());
        if (users.existsByEmailIgnoreCase(pending.getEmail())) {
            return new VerifyEmailResponse("Email confirmed. Sign in with your existing account password.", true);
        }
        if (users.existsByUsernameIgnoreCase(pending.getUsername())) {
            return new VerifyEmailResponse("This username is unavailable. Register again with a different username.", false);
        }
        User user = new User();
        user.setEmail(pending.getEmail());
        user.setUsername(pending.getUsername());
        user.setPasswordHash(pending.getPasswordHash());
        user.setJoinedAt(LocalDateTime.now());
        user.setNumberContributions(0);
        user.setTrustScore(0.0);
        user.setBanned(false);
        users.saveAndFlush(user);
        roles.save(UserRole.builder().id(new UserRoleId(user.getId(), "USER")).user(user).role("USER").build());
        return new VerifyEmailResponse("Email verified. You can now sign in.", true);
    }

    @Scheduled(fixedDelayString = "${app.auth.cleanup-ms:3600000}")
    @Transactional
    public void removeExpiredRegistrations() {
        registrations.deleteExpired(Instant.now());
    }

    private ResponseStatusException invalidLink() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "The verification link or password is invalid, expired, or already used. Please try again or register for a new link.");
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
