package com.studywebsite.support;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Small but structurally valid media files for upload tests. */
public final class MediaFixtures {

    private MediaFixtures() {
    }

    /** A one-page PDF produced by PDFBox. */
    public static byte[] pdf() {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(out);
            return out.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** 16-bit mono PCM WAV with a short run of silence. */
    public static byte[] wav() {
        int samples = 800;
        int dataSize = samples * 2;
        ByteBuffer buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(ascii("RIFF")).putInt(36 + dataSize).put(ascii("WAVE"));
        buffer.put(ascii("fmt ")).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16);
        buffer.put(ascii("data")).putInt(dataSize);
        return buffer.array();
    }

    /** Three MPEG-1 Layer III frames (128 kbit/s, 44.1 kHz, 417 bytes each) after an ID3v2 tag. */
    public static byte[] mp3() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{'I', 'D', '3', 4, 0, 0, 0, 0, 0, 10});
        out.writeBytes(new byte[10]);
        for (int frame = 0; frame < 3; frame++) {
            byte[] bytes = new byte[417];
            bytes[0] = (byte) 0xff;
            bytes[1] = (byte) 0xfb;
            bytes[2] = (byte) 0x90;
            bytes[3] = (byte) 0x64;
            out.writeBytes(bytes);
        }
        return out.toByteArray();
    }

    /** ISO base media file whose single track uses the given handler ("soun" or "vide"). */
    public static byte[] mp4(String handler) {
        byte[] ftyp = box("ftyp", concat(ascii("isom"), new byte[4], ascii("isommp42")));
        byte[] hdlrPayload = concat(new byte[4], new byte[4], ascii(handler), new byte[12], new byte[]{0});
        byte[] moov = box("moov", box("trak", box("mdia", box("hdlr", hdlrPayload))));
        return concat(ftyp, moov, box("mdat", new byte[64]));
    }

    /** WebM with an EBML header and a single Opus audio track declaration. */
    public static byte[] webmAudio() {
        return concat(new byte[]{0x1a, 0x45, (byte) 0xdf, (byte) 0xa3}, ascii("B\u0082\u0084webm"),
                new byte[32], ascii("A_OPUS"), new byte[64]);
    }

    /** Ogg page carrying an Opus identification header. */
    public static byte[] oggOpus() {
        return concat(ascii("OggS"), new byte[23], ascii("OpusHead"), new byte[64]);
    }

    private static byte[] box(String type, byte[] payload) {
        return concat(ByteBuffer.allocate(4).putInt(8 + payload.length).array(), ascii(type), payload);
    }

    private static byte[] ascii(String value) {
        return value.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.writeBytes(part);
        return out.toByteArray();
    }
}
