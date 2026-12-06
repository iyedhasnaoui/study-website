package com.studywebsite.service.media;

import com.studywebsite.support.MediaFixtures;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ThumbnailServiceTest {
    @TempDir Path thumbnails;
    @TempDir Path uploads;

    private ThumbnailService service() throws Exception {
        ThumbnailService service = new ThumbnailService(thumbnails.toString());
        service.init();
        return service;
    }

    private Path write(String name, byte[] bytes) throws Exception {
        return Files.write(uploads.resolve(name), bytes);
    }

    @Test
    void rendersAFourByThreeJpegOfThePageTop() throws Exception {
        // A tall page with a black bar at the top and a red block far below the 4:3 frame.
        byte[] pdf;
        try (PDDocument document = new PDDocument(); var out = new java.io.ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.setNonStrokingColor(Color.BLACK);
                content.addRect(0, PDRectangle.A4.getHeight() - 60, PDRectangle.A4.getWidth(), 60);
                content.fill();
                content.setNonStrokingColor(Color.RED);
                content.addRect(0, 0, PDRectangle.A4.getWidth(), 100);
                content.fill();
            }
            document.save(out);
            pdf = out.toByteArray();
        }

        String name = service().generate(write("a.pdf", pdf));

        assertThat(name).endsWith(".jpg");
        Path file = thumbnails.resolve(name);
        assertThat(Files.readAllBytes(file)).startsWith((byte) 0xFF, (byte) 0xD8); // a real JPEG, not the PDF
        BufferedImage image = ImageIO.read(file.toFile());
        assertThat(image.getWidth()).isEqualTo(480);
        assertThat(image.getHeight()).isEqualTo(360);
        assertThat(new Color(image.getRGB(240, 10)).getRed()).isLessThan(60);          // top of the page: the black bar
        Color bottom = new Color(image.getRGB(240, 350));
        assertThat(bottom.getGreen()).isGreaterThan(150);                              // cropped: the red block is not visible
    }

    @Test
    void extremelyTallPagesStayWithinBounds() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument(); var out = new java.io.ByteArrayOutputStream()) {
            document.addPage(new PDPage(new PDRectangle(20, 14_000)));
            document.save(out);
            pdf = out.toByteArray();
        }
        String name = service().generate(write("tall.pdf", pdf));
        assertThat(ImageIO.read(thumbnails.resolve(name).toFile()).getHeight()).isEqualTo(360);
    }

    @Test
    void unreadablePdfsGiveNoThumbnailAndLeaveNoFile() throws Exception {
        assertThat(service().generate(write("broken.pdf", "%PDF-1.4 not really".getBytes()))).isNull();
        try (var files = Files.list(thumbnails)) {
            assertThat(files.count()).isZero();
        }
    }

    @Test
    void loadRefusesPathsOutsideTheDirectory() throws Exception {
        ThumbnailService service = service();
        String name = service.generate(write("ok.pdf", MediaFixtures.pdf()));
        assertThat(service.load(name).exists()).isTrue();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.load("../ok.pdf")).isInstanceOf(IllegalArgumentException.class);
        service.delete(name);
        assertThat(Files.exists(thumbnails.resolve(name))).isFalse();
    }
}
