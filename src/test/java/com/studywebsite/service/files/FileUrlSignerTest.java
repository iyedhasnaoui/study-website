package com.studywebsite.service.files;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class FileUrlSignerTest {
    private final FileUrlSigner signer = new FileUrlSigner("a-signing-key-that-is-long-enough!!", "https://files.example/", Duration.ofMinutes(10));

    private static String param(String url, String name) {
        for (String part : url.substring(url.indexOf('?') + 1).split("&")) {
            if (part.startsWith(name + "=")) return part.substring(name.length() + 1);
        }
        throw new AssertionError(name);
    }

    @Test
    void signedLinkVerifiesUntilItExpires() {
        Instant expires = Instant.now().plusSeconds(60);
        String url = signer.url(FileUrlSigner.MATERIAL, 7, FileUrlSigner.INLINE, expires);

        assertThat(url).startsWith("https://files.example/files/material/7?d=inline&exp=");
        assertThat(signer.verify("material", 7, "inline", expires.getEpochSecond(), param(url, "sig"))).isTrue();
        Instant past = Instant.now().minusSeconds(1);
        String expired = signer.url(FileUrlSigner.MATERIAL, 7, FileUrlSigner.INLINE, past);
        assertThat(signer.verify("material", 7, "inline", past.getEpochSecond(), param(expired, "sig"))).isFalse();
    }

    @Test
    void changingAnyPartInvalidatesTheSignature() {
        Instant expires = Instant.now().plusSeconds(60);
        String sig = param(signer.url("material", 7, "inline", expires), "sig");
        long exp = expires.getEpochSecond();

        assertThat(signer.verify("material", 8, "inline", exp, sig)).isFalse();
        assertThat(signer.verify("forum", 7, "inline", exp, sig)).isFalse();
        assertThat(signer.verify("material", 7, "attachment", exp, sig)).isFalse();
        assertThat(signer.verify("material", 7, "inline", exp + 600, sig)).isFalse();
        assertThat(signer.verify("material", 7, "inline", exp, sig + "x")).isFalse();
        assertThat(signer.verify("material", 7, "inline", exp, null)).isFalse();
    }

    @Test
    void anotherKeyCannotForgeALink() {
        FileUrlSigner other = new FileUrlSigner("a-different-signing-key-of-length!!", "https://files.example", Duration.ofMinutes(10));
        Instant expires = Instant.now().plusSeconds(60);
        String forged = param(other.url("material", 7, "inline", expires), "sig");
        assertThat(signer.verify("material", 7, "inline", expires.getEpochSecond(), forged)).isFalse();
    }
}
