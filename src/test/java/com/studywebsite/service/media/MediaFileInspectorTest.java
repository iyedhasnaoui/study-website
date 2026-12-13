package com.studywebsite.service.media;

import com.studywebsite.service.media.MediaFileInspector.Category;
import com.studywebsite.support.MediaFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaFileInspectorTest {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory;

    private void rejectPdf(byte[] bytes) {
        var storage = new ForumAttachmentStorageService(directory.toString());
        assertThatThrownBy(() -> storage.store(new MockMultipartFile("file", "notes.pdf", "application/pdf", bytes)))
                .isInstanceOf(InvalidForumAttachmentException.class);
        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void validFilesAreAcceptedWithACanonicalMimeType() {
        assertThat(inspect("notes.pdf", "application/pdf", MediaFixtures.pdf(), Category.PDF)).isEqualTo("application/pdf");
        assertThat(inspect("tone.wav", "audio/x-wav", MediaFixtures.wav(), Category.AUDIO)).isEqualTo("audio/wav");
        assertThat(inspect("talk.mp3", "audio/mpeg", MediaFixtures.mp3(), Category.AUDIO)).isEqualTo("audio/mpeg");
        assertThat(inspect("talk.m4a", "audio/mp4", MediaFixtures.mp4("soun"), Category.AUDIO)).isEqualTo("audio/mp4");
        assertThat(inspect("clip.mp4", "video/mp4", MediaFixtures.mp4("vide"), Category.VIDEO)).isEqualTo("video/mp4");
        assertThat(inspect("clip.mov", "video/quicktime", MediaFixtures.mp4("vide"), Category.VIDEO)).isEqualTo("video/quicktime");
        assertThat(inspect("voice.webm", "audio/webm", MediaFixtures.webmAudio(), Category.AUDIO)).isEqualTo("audio/webm");
        assertThat(inspect("voice.ogg", "audio/ogg", MediaFixtures.oggOpus(), Category.AUDIO)).isEqualTo("audio/ogg");
    }

    @Test
    void theClientMimeTypeIsNotTrustedForTheStoredType() {
        // Learning materials may arrive without a recognised extension; the declared type picks the check,
        // but the stored type is derived from the verified content.
        assertThat(inspect("recording", "audio/mpeg", MediaFixtures.mp3(), Category.AUDIO)).isEqualTo("audio/mpeg");
        assertThat(inspect("upload.bin", "audio/x-m4a", MediaFixtures.mp4("soun"), Category.AUDIO)).isEqualTo("audio/mp4");
    }

    @Test
    void pdfsWithAValidHeaderButBrokenStructureAreRejected() {
        byte[] forged = "%PDF-1.7\nnot really a document\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        rejectPdf(forged);
        assertRejected("plain.pdf", "application/pdf", "hello".getBytes(StandardCharsets.US_ASCII), Category.PDF);
    }

    @Test
    void renamedOrForgedMediaIsRejected() {
        byte[] text = "just some text pretending to be media".repeat(20).getBytes(StandardCharsets.US_ASCII);
        assertRejected("song.mp3", "audio/mpeg", text, Category.AUDIO);
        assertRejected("song.aac", "audio/aac", text, Category.AUDIO);
        assertRejected("clip.mp4", "video/mp4", text, Category.VIDEO);
        assertRejected("voice.webm", "audio/webm", text, Category.AUDIO);
        assertRejected("voice.ogg", "audio/ogg", text, Category.AUDIO);
        // A single stray sync pattern is not enough for MPEG audio.
        byte[] lonelySync = new byte[2048];
        lonelySync[100] = (byte) 0xff;
        lonelySync[101] = (byte) 0xfb;
        lonelySync[102] = (byte) 0x90;
        assertRejected("song.mp3", "audio/mpeg", lonelySync, Category.AUDIO);
    }

    @Test
    void malformedWavWithAnInvalidFormatChunkIsRejected() {
        byte[] bytes = new byte[96];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, bytes, 0, 4);
        bytes[4] = 88;
        System.arraycopy("WAVEfmt ".getBytes(StandardCharsets.US_ASCII), 0, bytes, 8, 8);
        bytes[16] = 16; // fmt chunk size; format code and channel count are deliberately zero
        System.arraycopy("data".getBytes(StandardCharsets.US_ASCII), 0, bytes, 36, 4);
        bytes[40] = 52;
        assertRejected("fake.wav", "audio/wav", bytes, Category.AUDIO);
    }

    @Test
    void mediaCannotPretendToBeAnotherCategory() {
        assertRejected("clip.mp4", "audio/mp4", MediaFixtures.mp4("vide"), Category.AUDIO);
        assertRejected("talk.m4a", "video/mp4", MediaFixtures.mp4("soun"), Category.VIDEO);
        assertRejected("tone.wav", "video/mp4", MediaFixtures.wav(), Category.VIDEO);
        assertRejected("notes.pdf", "audio/mpeg", MediaFixtures.pdf(), Category.AUDIO);
        assertRejected("script.exe", "application/octet-stream", new byte[]{1, 2, 3}, Category.PDF);
    }

    private static String inspect(String name, String type, byte[] bytes, Category category) {
        return MediaFileInspector.inspect(new MockMultipartFile("file", name, type, bytes), category);
    }

    private static void assertRejected(String name, String type, byte[] bytes, Category category) {
        assertThatThrownBy(() -> inspect(name, type, bytes, category)).isInstanceOf(InvalidMediaFileException.class);
    }

    @Test
    void isolatedRendererRejectsPdfsOverThePageLimit() throws Exception {
        rejectPdf(pdfWithPages(PdfRenderWorker.MAX_PAGES + 1));
    }

    private static byte[] pdfWithPages(int pages) throws Exception {
        try (var document = new org.apache.pdfbox.pdmodel.PDDocument(); var out = new java.io.ByteArrayOutputStream()) {
            for (int page = 0; page < pages; page++) document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            document.save(out);
            return out.toByteArray();
        }
    }
}
