package com.studywebsite.service.media;

import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.GZIPOutputStream;

/** Runs only in the isolated renderer. Its output protocol contains dimensions and pixel values. */
public final class PdfRenderWorker {
    static final int MAX_PAGES = 150;
    static final int MAX_SIDE = 1600;
    static final long MAX_PIXELS = 50_000_000;
    static final long MAX_OUTPUT_BYTES = 64L * 1024 * 1024;

    private PdfRenderWorker() {}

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

                    var image = renderer.renderImage(index, Math.min(2f, (MAX_SIDE - 1f) / longestSide));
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
