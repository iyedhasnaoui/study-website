package com.studywebsite.service.media;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talks to a fake clamd to check the INSTREAM protocol and the fail-closed behavior. */
class ClamAvScannerTest {

    /** Reads one INSTREAM request, answers with the reply, and returns the bytes it received. */
    private static CompletableFuture<byte[]> serve(ServerSocket server, String reply) {
        return CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept()) {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                byte[] command = in.readNBytes(10);
                assertThat(new String(command, StandardCharsets.US_ASCII)).isEqualTo("zINSTREAM\0");
                java.io.ByteArrayOutputStream received = new java.io.ByteArrayOutputStream();
                int length;
                while ((length = in.readInt()) > 0) received.writeBytes(in.readNBytes(length));
                socket.getOutputStream().write((reply + "\0").getBytes(StandardCharsets.US_ASCII));
                return received.toByteArray();
            } catch (IOException exception) {
                throw new RuntimeException(exception);
            }
        });
    }

    private ClamAvScanner scannerFor(ServerSocket server) {
        return new ClamAvScanner("127.0.0.1", server.getLocalPort(), Duration.ofSeconds(5));
    }

    @Test
    void cleanReplyIsClean() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            byte[] content = new byte[200_000];
            java.util.Arrays.fill(content, (byte) 7);
            var received = serve(server, "stream: OK");

            assertThat(scannerFor(server).scan(new ByteArrayInputStream(content))).isEqualTo(FileScanner.Verdict.CLEAN);
            assertThat(received.get()).isEqualTo(content);
        }
    }

    @Test
    void foundReplyIsInfected() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            serve(server, "stream: Eicar-Test-Signature FOUND");
            assertThat(scannerFor(server).scan(new ByteArrayInputStream("x".getBytes()))).isEqualTo(FileScanner.Verdict.INFECTED);
        }
    }

    @Test
    void errorReplyGivesNoVerdict() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            serve(server, "INSTREAM size limit exceeded. ERROR");
            assertThatThrownBy(() -> scannerFor(server).scan(new ByteArrayInputStream("x".getBytes())))
                    .isInstanceOf(IOException.class);
        }
    }

    @Test
    void unreachableScannerFailsClosed() throws Exception {
        int closedPort;
        try (ServerSocket server = new ServerSocket(0)) {
            closedPort = server.getLocalPort();
        }
        ClamAvScanner scanner = new ClamAvScanner("127.0.0.1", closedPort, Duration.ofSeconds(2));
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{1});

        assertThatThrownBy(() -> scanner.requireClean(file)).isInstanceOf(ScannerUnavailableException.class);
    }
}
