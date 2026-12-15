package com.studywebsite.service.files;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/** Short-lived signed links to files on the separate file origin. The signature is the authorization. */
@Component
public class FileUrlSigner {
    private static final Logger log = LoggerFactory.getLogger(FileUrlSigner.class);

    public static final String MATERIAL = "material";
    public static final String FORUM = "forum";
    public static final String THUMB = "thumb";
    /** The replacement file (and its thumbnail) of a material edit under review; links go to its author only. */
    public static final String MATERIAL_PENDING = "material-pending";
    public static final String THUMB_PENDING = "thumb-pending";
    public static final String INLINE = "inline";
    public static final String ATTACHMENT = "attachment";

    private final byte[] key;
    private final String baseUrl;
    private final Duration ttl;

    public FileUrlSigner(
            @Value("${app.files.signing-key:}") String signingKey,
            @Value("${app.files.base-url:http://127.0.0.1:8080}") String baseUrl,
            @Value("${app.files.ttl:10m}") Duration ttl
    ) {
        if (signingKey.isBlank()) {
            // Fine for local development; set APP_FILES_SIGNING_KEY in production (and when running several instances).
            log.warn("app.files.signing-key is not set: using a random key. Signed file links will not survive a restart.");
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            this.key = random;
        } else {
            this.key = signingKey.getBytes(StandardCharsets.UTF_8);
        }
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.ttl = ttl;
        if (isLoopback(this.baseUrl)) {
            log.warn("app.files.base-url is {}: file links only work on this machine. On a server set APP_FILES_BASE_URL, "
                    + "APP_FILES_HOST and APP_FILES_SIGNING_KEY.", this.baseUrl);
        }
    }

    private static boolean isLoopback(String url) {
        return url.matches("(?i)https?://(localhost|127\\.[0-9.]+|\\[::1])(:\\d+)?(/.*)?");
    }

    public Instant expiryFromNow() {
        return Instant.now().plus(ttl);
    }

    public String url(String kind, long id, String disposition, Instant expires) {
        return baseUrl + "/files/" + kind + "/" + id + "?d=" + disposition + "&exp=" + expires.getEpochSecond()
                + "&sig=" + sign(kind, id, disposition, expires.getEpochSecond());
    }

    public boolean verify(String kind, long id, String disposition, long expiresEpochSecond, String signature) {
        if (signature == null || Instant.now().getEpochSecond() > expiresEpochSecond) return false;
        if (!INLINE.equals(disposition) && !ATTACHMENT.equals(disposition)) return false;
        return MessageDigest.isEqual(
                sign(kind, id, disposition, expiresEpochSecond).getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII));
    }

    private String sign(String kind, long id, String disposition, long expiresEpochSecond) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] digest = mac.doFinal((kind + "|" + id + "|" + disposition + "|" + expiresEpochSecond)
                    .getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC is not available", exception);
        }
    }
}
