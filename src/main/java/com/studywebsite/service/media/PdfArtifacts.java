package com.studywebsite.service.media;

import jakarta.persistence.EntityNotFoundException;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;

import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.GZIPInputStream;

public final class PdfArtifacts {
    private static final String SUFFIX = ".rendered.pdf";
    private static final String DOCUMENT = "document.pdf";

    private PdfArtifacts() {}

    public static String filename(UUID id) {
        return id + SUFFIX;
    }

    public static boolean isRendered(String filename) {
        return filename != null && filename.endsWith(SUFFIX);
    }

    public static long render(MultipartFile file, Path destination) {
        Path stage = null;
        try {
            FileRollback.requireHeadroom(destination.getParent(), file.getSize() + 2 * PdfRenderWorker.MAX_OUTPUT_BYTES);
            stage = Files.createTempDirectory(destination.getParent(), ".pdf-render-");
            Path input = stage.resolve("source.pdf");
            Path output = stage.resolve("pixels.gz");
            try (var stream = file.getInputStream()) {
                Files.copy(stream, input);
            }
            runWorker(input, output);
            Files.delete(input);

            Path artifacts = stage.resolve("artifacts");
            Files.createDirectory(artifacts);
            long bytes = rebuild(output, artifacts);
            Files.move(artifacts, destination);
            FileRollback.registerDirectory(destination);
            return bytes;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("PDF rendering was interrupted", exception);
        } catch (IOException exception) {
            throw new IllegalArgumentException("The PDF could not be safely rendered", exception);
        } finally {
            if (stage != null) FileRollback.deleteDirectory(stage);
        }
    }

    public static int pageCount(Resource document) throws IOException {
        if (!document.exists() || !isRendered(document.getFile().getParentFile().getName())) return 0;
        try (var files = Files.list(document.getFile().toPath().getParent())) {
            return Math.toIntExact(files.filter(path -> path.getFileName().toString().matches("[1-9][0-9]*\\.jpg"))
                    .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).count());
        }
    }

    public static Resource page(Resource document, int number) throws IOException {
        if (!isRendered(document.getFile().getParentFile().getName()) || number < 1 || number > PdfRenderWorker.MAX_PAGES) throw new EntityNotFoundException("Page not found");
        Path path = document.getFile().toPath().resolveSibling(number + ".jpg");
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new EntityNotFoundException("Page not found");
        return new FileSystemResource(path);
    }

    public static void delete(Path stored) {
        if (isRendered(stored.getFileName().toString())) {
            FileRollback.deleteDirectory(stored);
        } else {
            FileRollback.delete(stored);
        }
    }

    public static Path document(Path stored) {
        return isRendered(stored.getFileName().toString()) ? stored.resolve(DOCUMENT) : stored;
    }

    private static void runWorker(Path input, Path output) throws IOException, InterruptedException {
        String testJar = System.getProperty("study.test.pdf-worker-jar");
        String name = "study-pdf-" + UUID.randomUUID();
        List<String> command = testJar == null
                ? List.of("docker", "run", "--rm", "--name", name, "-i", "--network=none", "--read-only",
                        "--tmpfs", "/tmp:rw,noexec,nosuid,size=80m", "--memory=512m", "--memory-swap=512m",
                        "--cpus=1", "--pids-limit=64", "--cap-drop=ALL", "--security-opt=no-new-privileges=true",
                        "--log-driver=none", "--pull=never", "study-pdf-worker")
                : List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Xmx320m", "-Djava.awt.headless=true", "-Djava.io.tmpdir=" + input.getParent(), "-jar", testJar);

        var builder = new ProcessBuilder(command)
                .redirectInput(input.toFile())
                .redirectError(testJar == null ? ProcessBuilder.Redirect.DISCARD : ProcessBuilder.Redirect.INHERIT);
        if (testJar != null) builder.environment().clear();

        Process process = builder.start();
        var capture = new FutureTask<Void>(() -> {
            try (var pixels = process.getInputStream(); var file = Files.newOutputStream(output)) {
                byte[] buffer = new byte[8192];
                long bytes = 0;
                for (int count; (count = pixels.read(buffer)) != -1;) {
                    bytes += count;
                    if (bytes > PdfRenderWorker.MAX_OUTPUT_BYTES) throw new IOException("PDF worker output is too large");
                    file.write(buffer, 0, count);
                }
            }
            return null;
        });
        Thread reader = new Thread(capture, "pdf-render-output");
        reader.setDaemon(true);
        try {
            reader.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
                if (capture.isDone()) capture.get();
                if (System.nanoTime() >= deadline) throw new IOException("PDF worker timed out");
            }
            capture.get(1, TimeUnit.SECONDS);
            if (process.exitValue() != 0) throw new IOException("PDF worker could not render the document");
        } catch (ExecutionException | TimeoutException exception) {
            throw new IOException("PDF worker output could not be read", exception);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                if (testJar == null) {
                    Process cleanup = new ProcessBuilder("docker", "rm", "-f", name)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                    if (!cleanup.waitFor(5, TimeUnit.SECONDS)) cleanup.destroyForcibly();
                }
                reader.join(1000);
            }
        }
    }

    /** Invisible text follows the raster page, using only a trusted local font. */
    private static void writeText(DataInputStream input, PDPageContentStream content, PDType0Font font,
                                  int width, int height, int count) throws IOException {
        content.beginText();
        content.setRenderingMode(RenderingMode.NEITHER);
        for (int i = 0; i < count; i++) {
            float x = input.readFloat();
            float y = input.readFloat();
            float size = input.readFloat();
            float advance = input.readFloat();
            float angle = input.readFloat();
            String text = input.readUTF();
            if (!(x >= 0 && x <= width && y >= 0 && y <= height && size >= 1 && size <= height
                    && advance > 0 && advance <= Math.max(width, height) && Math.abs(angle) < 10)
                    || text.isEmpty() || text.length() > PdfRenderWorker.MAX_GLYPH_LENGTH
                    || text.codePoints().anyMatch(Character::isISOControl)) continue;
            float units;
            try {
                units = font.getStringWidth(text);
            } catch (IllegalArgumentException unsupportedGlyph) {
                continue;
            }
            if (units <= 0) continue;
            content.setFont(font, size);
            content.setHorizontalScaling(Math.min(500f, Math.max(10f, 100_000f * advance / (size * units))));
            content.setTextMatrix(Matrix.getRotateInstance(angle, x, height - y));
            content.showText(text);
        }
        content.endText();
    }

    private static long rebuild(Path output, Path artifacts) throws IOException {
        long bytes = 0;
        long pixels = 0;
        try (var input = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(output))));
             var document = new PDDocument(IOUtils.createTempFileOnlyStreamCache())) {
            if (input.readInt() != PdfRenderWorker.FORMAT) throw new IOException("Rebuild the PDF worker image");
            PDType0Font font;
            try (var stream = PDDocument.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
                font = PDType0Font.load(document, stream);
            }
            int glyphsLeft = PdfRenderWorker.MAX_GLYPHS;
            int pages = input.readInt();
            if (pages < 1 || pages > PdfRenderWorker.MAX_PAGES) throw new IOException("Invalid PDF page count");
            for (int index = 1; index <= pages; index++) {
                int width = input.readInt();
                int height = input.readInt();
                pixels += (long) width * height;
                if (width < 1 || height < 1 || width > PdfRenderWorker.MAX_SIDE || height > PdfRenderWorker.MAX_SIDE
                        || pixels > PdfRenderWorker.MAX_PIXELS) {
                    throw new IOException("Invalid PDF page dimensions");
                }

                var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                try {
                    int[] row = new int[width];
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) row[x] = input.readInt();
                        image.setRGB(0, y, width, 1, row, 0, width);
                    }
                    var jpeg = JPEGFactory.createFromImage(document, image, 0.96f);
                    try (var jpegBytes = jpeg.getCOSObject().createRawInputStream()) {
                        bytes += Files.copy(jpegBytes, artifacts.resolve(index + ".jpg"));
                    }
                    if (bytes > PdfRenderWorker.MAX_OUTPUT_BYTES / 2) throw new IOException("PDF images are too large");

                    var page = new PDPage(new PDRectangle(width, height));
                    document.addPage(page);
                    try (var content = new PDPageContentStream(document, page)) {
                        content.drawImage(jpeg, 0, 0, width, height);
                        int count = input.readInt();
                        if (count < 0 || count > glyphsLeft) throw new IOException("Invalid text count");
                        glyphsLeft -= count;
                        if (count > 0) writeText(input, content, font, width, height, count);
                    }
                } finally {
                    image.flush();
                }
            }
            if (input.read() != -1) throw new IOException("Unexpected data from PDF worker");
            Path pdf = artifacts.resolve(DOCUMENT);
            document.save(pdf.toFile());
            bytes += Files.size(pdf);
        }
        if (bytes > PdfRenderWorker.MAX_OUTPUT_BYTES) throw new IOException("PDF artifacts are too large");
        return Files.size(artifacts.resolve(DOCUMENT));
    }
}
