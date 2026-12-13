package com.studywebsite.service.media;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Renders page 1 of a PDF into a small 4:3 JPEG. The server draws the page itself and writes a brand-new JPEG, so the
 * stored file never contains anything from the uploaded document except the picture.
 */
@Service
public class ThumbnailService {
    private static final Logger log = LoggerFactory.getLogger(ThumbnailService.class);

    static final int WIDTH = 480;
    static final int HEIGHT = 360; // 4:3
    private static final int MAX_RENDER_HEIGHT = 2_000; // bounds memory for very tall pages
    private static final long TIMEOUT_SECONDS = 20;

    private final Path root;
    private final ExecutorService renderer = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "thumbnail-render");
        thread.setDaemon(true);
        return thread;
    });

    public ThumbnailService(@Value("${app.upload.thumbnail-directory:uploads/thumbnails}") String directory) {
        this.root = Path.of(directory).toAbsolutePath().normalize();
    }

    @PostConstruct
    void init() throws IOException {
        Files.createDirectories(root);
    }

    @PreDestroy
    void shutdown() {
        renderer.shutdownNow();
    }

    /**
     * Creates the thumbnail for a stored PDF and returns its file name, or null when it could not be made (a broken
     * or hostile PDF, a timeout). The caller keeps going: a card without thumbnail shows a placeholder.
     */
    public String generate(Path pdf) {
        Path target = root.resolve(UUID.randomUUID() + ".jpg").normalize();
        Future<?> job = renderer.submit(() -> {
            render(pdf, target);
            return null;
        });
        try {
            job.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            FileRollback.deleteUnlessCommitted(target);
            return target.getFileName().toString();
        } catch (Exception exception) {
            job.cancel(true);
            FileRollback.delete(target);
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("No thumbnail for {}: {}", pdf.getFileName(), exception.toString());
            return null;
        }
    }

    private void render(Path pdf, Path target) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            PDPage page = document.getPage(0);
            float pageWidth = page.getCropBox().getWidth();
            float pageHeight = page.getCropBox().getHeight();
            if (pageWidth <= 0 || pageHeight <= 0) throw new IOException("Page has no size");
            float scale = Math.min(WIDTH / pageWidth, MAX_RENDER_HEIGHT / pageHeight);
            BufferedImage rendered = new PDFRenderer(document).renderImage(0, scale, ImageType.RGB);

            // Fit to the thumbnail width, anchored to the top of the page; whatever is below the 4:3 frame is cropped.
            int drawWidth = Math.min(WIDTH, rendered.getWidth());
            int drawHeight = Math.round(rendered.getHeight() * (drawWidth / (float) rendered.getWidth()));
            BufferedImage thumbnail = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
            var graphics = thumbnail.createGraphics();
            try {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, WIDTH, HEIGHT);
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.drawImage(rendered, (WIDTH - drawWidth) / 2, 0, drawWidth, drawHeight, null);
            } finally {
                graphics.dispose();
            }
            writeJpeg(thumbnail, target);
        }
    }

    private static void writeJpeg(BufferedImage image, Path target) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(Files.newOutputStream(target))) {
            ImageWriteParam parameters = writer.getDefaultWriteParam();
            parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            parameters.setCompressionQuality(0.82f);
            writer.setOutput(output);
            writer.write(null, new IIOImage(image, null, null), parameters);
        } finally {
            writer.dispose();
        }
    }

    public FileSystemResource load(String filename) {
        Path path = root.resolve(filename).normalize();
        if (!path.startsWith(root) || !Files.isRegularFile(path)) {
            throw new IllegalArgumentException("Thumbnail not found");
        }
        return new FileSystemResource(path);
    }

    public void delete(String filename) {
        if (filename == null) return;
        Path path = root.resolve(filename).normalize();
        if (path.startsWith(root)) FileRollback.delete(path);
    }
}
