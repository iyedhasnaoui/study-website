package com.studywebsite.service.media;

import com.studywebsite.model.ForumAttachmentType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ForumAttachmentStorageServiceTest {

    Path temporaryDirectory;

    @BeforeEach
    void createTestDirectory() throws IOException {
        temporaryDirectory = Path.of("build", "test-media-storage", UUID.randomUUID().toString());
        Files.createDirectories(temporaryDirectory);
    }

    @AfterEach
    void removeTestDirectory() throws IOException {
        if (!Files.exists(temporaryDirectory)) {
            return;
        }
        try (var paths = Files.walk(temporaryDirectory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    @Test
    void storesAndLoadsAValidPdfUsingAnOpaqueFilename() throws Exception {
        ForumAttachmentStorageService service = new ForumAttachmentStorageService(temporaryDirectory.toString());
        service.initializeStorage();
        MockMultipartFile file = new MockMultipartFile(
                "files",
                "study plan.pdf",
                "application/pdf",
                validPdf()
        );

        ForumAttachmentStorageService.StoredFile stored = service.store(file);

        assertThat(stored.originalFilename()).isEqualTo("study plan.pdf");
        assertThat(stored.type()).isEqualTo(ForumAttachmentType.PDF);
        assertThat(stored.storedFilename()).endsWith(".pdf").doesNotContain("study plan");
        var document = service.load(stored.storedFilename());
        assertThat(PdfArtifacts.pageCount(document)).isEqualTo(1);
        var preview = PdfArtifacts.page(document, 1);
        try (var stream = preview.getInputStream()) {
            assertThat(javax.imageio.ImageIO.read(stream).getWidth()).isPositive();
        }
        assertThat(stored.sizeBytes()).isEqualTo(document.contentLength() + preview.contentLength());
        try (var files = Files.list(temporaryDirectory)) {
            assertThat(files.map(Path::getFileName).map(Path::toString)).containsExactly(stored.storedFilename());
        }
        try (var rebuilt = org.apache.pdfbox.Loader.loadPDF(document.getFile())) {
            assertThat(rebuilt.getNumberOfPages()).isEqualTo(1);
            assertThat(rebuilt.getDocumentCatalog().getOpenAction()).isNull();
            assertThat(rebuilt.getDocumentCatalog().getNames()).isNull();
            assertThat(rebuilt.getPage(0).getAnnotations()).isEmpty();
        }

        service.delete(stored.storedFilename());
        assertThat(Files.exists(temporaryDirectory.resolve(stored.storedFilename()))).isFalse();
    }

    @Test
    void rejectsFilesOutsideTheSupportedMediaTypes() {
        ForumAttachmentStorageService service = new ForumAttachmentStorageService(temporaryDirectory.toString());
        service.initializeStorage();
        MockMultipartFile file = new MockMultipartFile(
                "files",
                "script.exe",
                "application/octet-stream",
                new byte[]{1, 2, 3}
        );

        assertThatThrownBy(() -> service.store(file))
                .isInstanceOf(InvalidForumAttachmentException.class)
                .hasMessageContaining("Only PDF, audio, and video");
    }

    @Test
    void rejectsAFileThatOnlyPretendsToBeAPdf() {
        ForumAttachmentStorageService service = new ForumAttachmentStorageService(temporaryDirectory.toString());
        service.initializeStorage();
        MockMultipartFile file = new MockMultipartFile(
                "files",
                "fake.pdf",
                "application/pdf",
                "not a real PDF".getBytes()
        );

        assertThatThrownBy(() -> service.store(file))
                .isInstanceOf(InvalidForumAttachmentException.class)
                .hasMessageContaining("valid PDF data");
    }

    @Test
    void rejectsAFileWhoseMimeTypeDoesNotMatchItsExtension() {
        ForumAttachmentStorageService service = new ForumAttachmentStorageService(temporaryDirectory.toString());
        service.initializeStorage();
        MockMultipartFile file = new MockMultipartFile(
                "files",
                "recording.mp3",
                "image/png",
                new byte[]{1, 2, 3}
        );

        assertThatThrownBy(() -> service.store(file))
                .isInstanceOf(InvalidForumAttachmentException.class)
                .hasMessageContaining("does not match");
    }

    private byte[] validPdf() throws IOException {
        try (var document = new org.apache.pdfbox.pdmodel.PDDocument(); var bytes = new java.io.ByteArrayOutputStream()) {
            var page = new org.apache.pdfbox.pdmodel.PDPage();
            document.addPage(page);
            document.getDocumentCatalog().setOpenAction(
                    new org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript("void 0"));
            var link = new org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink();
            var action = new org.apache.pdfbox.pdmodel.interactive.action.PDActionURI();
            action.setURI("https://example.test/");
            link.setAction(action);
            page.getAnnotations().add(link);
            document.save(bytes);
            return bytes.toByteArray();
        }
    }
}
