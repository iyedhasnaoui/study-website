package com.studywebsite.service.media;

import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.util.ArrayList;
import java.util.List;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.GZIPOutputStream;

/** Runs only in the isolated renderer. Only bounded pixels and positioned Unicode leave the worker. */
public final class PdfRenderWorker {
    static final int MAX_PAGES = 150;
    static final int FORMAT = 0x49414302;
    static final int MAX_SIDE = 3200;
    static final int MAX_GLYPHS = 250_000;
    static final int MAX_GLYPH_LENGTH = 16;
    static final long MAX_PIXELS = 100_000_000;
    static final long MAX_OUTPUT_BYTES = 64L * 1024 * 1024;

    private PdfRenderWorker() {}

    private record Glyph(float x, float y, float size, float width, float angle, String text) {}

    // Capture positions without transferring source fonts, actions or PDF objects to the backend.
    private static final class TextCollector extends PDFTextStripper {
        private final List<List<Glyph>> positions = new ArrayList<>();
        private int remaining = MAX_GLYPHS;

        TextCollector(int pages) throws IOException {
            for (int i = 0; i < pages; i++) positions.add(new ArrayList<>());
        }

        @Override
        protected void processTextPosition(TextPosition t) {
            String text = t.getUnicode();
            if (remaining == 0 || text == null || text.isEmpty() || text.length() > MAX_GLYPH_LENGTH) return;
            var matrix = t.getTextMatrix();
            float angle = (float) (Math.atan2(matrix.getShearY(), matrix.getScaleX()) - Math.toRadians(t.getRotation()));
            positions.get(getCurrentPageNo() - 1).add(new Glyph(t.getX(), t.getY(), t.getYScale(),
                    t.getWidthDirAdj(), angle, text));
            remaining--;
        }

        void writePage(DataOutputStream output, int index, float scale) throws IOException {
            var glyphs = positions.get(index);
            output.writeInt(glyphs.size());
            for (Glyph glyph : glyphs) {
                output.writeFloat(glyph.x * scale);
                output.writeFloat(glyph.y * scale);
                output.writeFloat(glyph.size * scale);
                output.writeFloat(glyph.width * scale);
                output.writeFloat(glyph.angle);
                output.writeUTF(glyph.text);
            }
        }
    }

    public static void main(String[] args) throws IOException {
        Path input = Files.createTempFile("source-", ".pdf");
        try {
            Files.copy(System.in, input, StandardCopyOption.REPLACE_EXISTING);
            try (var read = new RandomAccessReadBufferedFile(input.toFile());
                 var source = new PDFParser(read).parse(false);
                 var output = new DataOutputStream(new java.io.BufferedOutputStream(new GZIPOutputStream(System.out)))) {
                int pages = source.getNumberOfPages();
                if (source.isEncrypted() || pages < 1 || pages > MAX_PAGES) {
                    throw new IOException("Unsupported PDF encryption or page count");
                }

                var text = new TextCollector(pages);
                text.writeText(source, java.io.Writer.nullWriter());
                output.writeInt(FORMAT);
                output.writeInt(pages);
                var renderer = new PDFRenderer(source);
                renderer.setSubsamplingAllowed(true);
                long pixels = 0;
                for (int index = 0; index < pages; index++) {
                    PDRectangle box = source.getPage(index).getCropBox();
                    float longestSide = Math.max(box.getWidth(), box.getHeight());
                    if (!Float.isFinite(longestSide) || box.getWidth() < 1 || box.getHeight() < 1) {
                        throw new IOException("Invalid page dimensions");
                    }

                    // Share the pixel budget across pages rather than rejecting longer documents at high DPI.
                    double budget = (double) (MAX_PIXELS - pixels) / (pages - index);
                    float scale = (float) Math.min(Math.min(4, (MAX_SIDE - 1f) / longestSide),
                            Math.sqrt(budget / ((double) box.getWidth() * box.getHeight())));
                    var image = renderer.renderImage(index, scale);
                    try {
                        int width = image.getWidth();
                        int height = image.getHeight();
                        pixels += (long) width * height;
                        if (width > MAX_SIDE || height > MAX_SIDE || pixels > MAX_PIXELS) {
                            throw new IOException("PDF exceeds the rendering pixel limit");
                        }
                        output.writeInt(width);
                        output.writeInt(height);
                        int[] row = new int[width];
                        for (int y = 0; y < height; y++) {
                            image.getRGB(0, y, width, 1, row, 0, width);
                            for (int color : row) output.writeInt(color);
                        }
                        text.writePage(output, index, scale);
                    } finally {
                        image.flush();
                    }
                }
            }
        } finally {
            Files.deleteIfExists(input);
        }
    }
}
