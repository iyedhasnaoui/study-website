package com.studywebsite.security;

import com.studywebsite.service.media.FileRollback;
import com.studywebsite.service.media.MediaFileInspector;
import com.studywebsite.service.media.ForumAttachmentStorageService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.assertj.core.api.Assertions.*;

class SecurityControlsTest {
    @TempDir Path directory;

    @Test void rateLimitsExpireAndDoNotLockAccountsPermanently() {
        AtomicLong now = new AtomicLong();
        Clock clock = new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return this; }
            public Instant instant() { return Instant.ofEpochMilli(now.get()); }
        };
        RequestLimits limits = new RequestLimits(clock);
        limits.check("account", 2, Duration.ofMinutes(1));
        limits.check("account", 2, Duration.ofMinutes(1));
        assertThatThrownBy(() -> limits.check("account", 2, Duration.ofMinutes(1)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        limits.check("other-account", 2, Duration.ofMinutes(1));
        now.set(60000);
        assertThatCode(() -> limits.check("account", 2, Duration.ofMinutes(1))).doesNotThrowAnyException();
    }

    @Test void forgedPdfAudioAndVideoAreRejected() {
        for (String extension : new String[]{"pdf", "mp3", "wav", "mp4", "webm", "ogg", "m4a", "aac"}) {
            var file = new MockMultipartFile("files", "fake." + extension, "application/octet-stream", "<script>bad()</script>".getBytes());
            String category = extension.equals("pdf") ? "pdf" : extension.equals("mp4") || extension.equals("webm") ? "video" : "audio";
            assertThatThrownBy(() -> MediaFileInspector.inspect(file, category)).isInstanceOf(com.studywebsite.service.media.InvalidForumAttachmentException.class)
                    .as("forged %s", extension);
        }
    }

    @Test void validWavReceivesCanonicalMimeAndCannotPretendToBeVideo() {
        byte[] data = new byte[48];
        System.arraycopy("RIFF".getBytes(), 0, data, 0, 4);
        System.arraycopy("WAVEfmt ".getBytes(), 0, data, 8, 8);
        System.arraycopy("data".getBytes(), 0, data, 36, 4);
        var buffer = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(4, 40); buffer.putInt(16, 16); buffer.putShort(20, (short) 1);
        buffer.putShort(22, (short) 1); buffer.putInt(24, 8000); buffer.putInt(28, 16000);
        buffer.putShort(32, (short) 2); buffer.putShort(34, (short) 16); buffer.putInt(40, 4);
        var file = new MockMultipartFile("files", "voice.wav", "audio/x-wav", data);
        assertThat(MediaFileInspector.inspect(file, "audio")).isEqualTo("audio/wav");
        assertThatThrownBy(() -> MediaFileInspector.inspect(file, "video")).isInstanceOf(RuntimeException.class);
    }

    @Test void databaseRollbackRemovesFilesAndCommitKeepsThem() throws Exception {
        for (int status : new int[]{TransactionSynchronization.STATUS_ROLLED_BACK, TransactionSynchronization.STATUS_COMMITTED}) {
            Path file = Files.writeString(directory.resolve("upload-" + status), "content");
            TransactionSynchronizationManager.initSynchronization();
            try {
                FileRollback.register(file);
                for (var synchronization : TransactionSynchronizationManager.getSynchronizations()) synchronization.afterCompletion(status);
                assertThat(Files.exists(file)).isEqualTo(status == TransactionSynchronization.STATUS_COMMITTED);
            } finally { TransactionSynchronizationManager.clearSynchronization(); }
        }
    }

    @Test void forgedPdfWithValidHeaderAndFooterIsRejectedByParser() {
        var file = new MockMultipartFile("files", "fake.pdf", "application/pdf", "%PDF-1.4\nnot a PDF\n%%EOF".getBytes());
        var storage = new ForumAttachmentStorageService(directory.toString());
        assertThatThrownBy(() -> storage.store(file))
                .isInstanceOf(com.studywebsite.service.media.InvalidForumAttachmentException.class)
                .hasMessage("The PDF could not be safely rendered");
    }

    @Test void authenticationSourceLimitIgnoresSpoofedForwardedHeaders() throws Exception {
        var filter = new AuthenticationAbuseFilter();
        java.util.concurrent.atomic.AtomicInteger allowed = new java.util.concurrent.atomic.AtomicInteger();
        for (int i = 0; i < 61; i++) {
            var request = new org.springframework.mock.web.MockHttpServletRequest("POST", "/api/auth/login");
            request.setRemoteAddr("192.0.2.1");
            request.addHeader("X-Forwarded-For", "203.0.113." + i);
            var response = new org.springframework.mock.web.MockHttpServletResponse();
            var method = com.studywebsite.controller.auth.AuthController.class.getMethod("login",
                    com.studywebsite.dto.auth.LoginRequest.class, jakarta.servlet.http.HttpServletRequest.class);
            var handler = new org.springframework.web.method.HandlerMethod(
                    org.mockito.Mockito.mock(com.studywebsite.controller.auth.AuthController.class), method);
            if (i == 60) {
                assertThatThrownBy(() -> filter.preHandle(request, response, handler))
                        .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            } else if (filter.preHandle(request, response, handler)) allowed.incrementAndGet();
        }
        assertThat(allowed.get()).isEqualTo(60);
    }
}
