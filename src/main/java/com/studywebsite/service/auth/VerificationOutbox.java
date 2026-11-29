package com.studywebsite.service.auth;

import com.studywebsite.model.PendingRegistration;
import com.studywebsite.model.VerificationMailOutbox;
import com.studywebsite.repository.VerificationMailOutboxRepository;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Atomic registration/outbox writes; at-least-once SMTP delivery with encrypted bearer proofs. */
@Service
public class VerificationOutbox {
    private static final Logger LOG = LoggerFactory.getLogger(VerificationOutbox.class);
    private final VerificationMailOutboxRepository repository;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();
    public VerificationOutbox(VerificationMailOutboxRepository repository,
            @Value("${app.auth.outbox-key:}") String encodedKey) {
        this.repository = repository;
        try {
            byte[] bytes = Base64.getDecoder().decode(encodedKey);
            if (bytes.length != 32) throw new IllegalArgumentException();
            key = new SecretKeySpec(bytes, "AES");
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Set VERIFICATION_OUTBOX_KEY to a persistent Base64-encoded 32-byte secret");
        }
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void enqueue(PendingRegistration pending, String token) {
        var row = new VerificationMailOutbox();
        row.setTokenHash(pending.getTokenHash()); row.setEmail(pending.getEmail());
        row.setExpiresAt(pending.getExpiresAt()); row.setNextAttemptAt(Instant.now());
        row.setEncryptedToken(encrypt(token, row.getTokenHash()));
        repository.save(row);
    }
    @Transactional(readOnly=true)
    public List<String> due() { return repository.due(Instant.now(), PageRequest.of(0,20)); }

    @Transactional
    public void deliver(String hash, Consumer<VerificationMailRequested> send) {
        var row = repository.lock(hash).orElse(null);
        if (row == null) return;
        Instant now = Instant.now();
        if (!row.getExpiresAt().isAfter(now)) { repository.delete(row); return; }
        if (row.getNextAttemptAt().isAfter(now)) return;
        try {
            send.accept(new VerificationMailRequested(row.getEmail(), decrypt(row.getEncryptedToken(), hash)));
            repository.delete(row);
        } catch (RuntimeException failure) {
            int attempts = Math.min(row.getAttempts()+1, 1000);
            row.setAttempts(attempts);
            row.setNextAttemptAt(now.plusSeconds(Math.min(3600, 30L << Math.min(attempts-1,7))));
            LOG.warn("Verification delivery deferred ({}); check SMTP/outbox configuration", failure.getClass().getSimpleName());
        }
    }
    @Scheduled(fixedDelayString="${app.auth.cleanup-ms:3600000}")
    @Transactional
    public void cleanup() { repository.deleteExpired(Instant.now()); }

    private String encrypt(String token, String hash) {
        try {
            byte[] nonce = new byte[12]; random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128,nonce));
            cipher.updateAAD(hash.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
            byte[] payload = new byte[nonce.length+encrypted.length];
            System.arraycopy(nonce,0,payload,0,nonce.length); System.arraycopy(encrypted,0,payload,nonce.length,encrypted.length);
            return Base64.getEncoder().encodeToString(payload);
        } catch (Exception error) { throw new IllegalStateException("Could not protect verification mail"); }
    }
    private String decrypt(String payload, String hash) {
        try {
            byte[] bytes = Base64.getDecoder().decode(payload);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,bytes,0,12));
            cipher.updateAAD(hash.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(bytes,12,bytes.length-12),StandardCharsets.UTF_8);
        } catch (Exception error) { throw new IllegalStateException("Could not read protected verification mail"); }
    }
}
