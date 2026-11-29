package com.studywebsite.service.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.web.multipart.MultipartFile;

/** Bounded content/container checks, independent of the client-supplied MIME type. */
public final class MediaFileInspector {
    private MediaFileInspector() {}

    public static String inspect(MultipartFile file, String category) {
        if (file == null || file.isEmpty() || file.getSize() > 50L * 1024 * 1024) {
            throw new InvalidForumAttachmentException("Choose a non-empty media file of at most 50 MB");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        try (InputStream in = file.getInputStream()) {
            byte[] head = in.readNBytes(65536);
            String text = new String(head, StandardCharsets.ISO_8859_1);
            boolean valid;
            String mime;
            switch (ext) {
                case "pdf" -> {
                    valid = category.equals("pdf") && text.matches("(?s)^%PDF-[12]\\.[0-9].*");
                    try (InputStream tail = file.getInputStream()) {
                        tail.skipNBytes(Math.max(0, file.getSize() - 2048));
                        valid &= new String(tail.readNBytes(2048), StandardCharsets.ISO_8859_1).contains("%%EOF");
                    }
                    mime = "application/pdf";
                    if (valid) validatePdf(file);
                }
                case "wav" -> {
                    valid = category.equals("audio") && validWav(file);
                    mime = "audio/wav";
                }
                case "mp3", "aac" -> {
                    valid = category.equals("audio") && hasAudioFrame(head, ext.equals("aac"));
                    if (!valid && category.equals("audio") && text.startsWith("ID3") && head.length >= 10) {
                        long tagLength = 10;
                        for (int i = 6; i < 10; i++) tagLength += (long) (head[i] & 127) << (7 * (9 - i));
                        try (InputStream frames = file.getInputStream()) {
                            frames.skipNBytes(tagLength);
                            valid = hasAudioFrame(frames.readNBytes(65536), ext.equals("aac"));
                        }
                    }
                    mime = ext.equals("mp3") ? "audio/mpeg" : "audio/aac";
                }
                case "ogg", "oga", "ogv" -> {
                    boolean audio = text.contains("OpusHead") || text.contains("vorbis") || text.contains("Speex   ");
                    boolean video = text.contains("theora");
                    valid = text.startsWith("OggS") && head.length >= 27
                            && (category.equals("audio") ? audio && !video : category.equals("video") && video);
                    mime = category + "/ogg";
                }
                case "webm" -> {
                    boolean ebml = head.length >= 4 && (head[0] & 255) == 0x1a && (head[1] & 255) == 0x45
                            && (head[2] & 255) == 0xdf && (head[3] & 255) == 0xa3;
                    boolean audio = text.contains("A_OPUS") || text.contains("A_VORBIS");
                    boolean video = text.contains("V_VP8") || text.contains("V_VP9") || text.contains("V_AV1");
                    valid = ebml && text.contains("webm")
                            && (category.equals("audio") ? audio && !video : category.equals("video") && video);
                    mime = category + "/webm";
                }
                case "mp4", "m4a", "m4v", "mov" -> {
                    boolean container = head.length >= 16 && (text.substring(4).startsWith("ftyp")
                            || (ext.equals("mov") && (text.substring(4).startsWith("moov") || text.substring(4).startsWith("mdat"))));
                    boolean[] handlers = mp4Handlers(file);
                    boolean audio = handlers[0];
                    boolean video = handlers[1];
                    valid = container && (category.equals("audio") ? audio && !video : category.equals("video") && video);
                    mime = ext.equals("mov") ? "video/quicktime" : category + "/mp4";
                }
                default -> throw new InvalidForumAttachmentException("Only PDF, audio, and video files with supported extensions are allowed");
            }
            if (!valid) throw new InvalidForumAttachmentException("The file does not contain valid " + category.toUpperCase(Locale.ROOT) + " data");
            String declared = file.getContentType();
            if (declared != null && !declared.isBlank() && !declared.equalsIgnoreCase("application/octet-stream")) {
                String actualCategory = mime.equals("application/pdf") ? "application/pdf" : category + "/";
                if (!declared.toLowerCase(Locale.ROOT).startsWith(actualCategory)) {
                    throw new InvalidForumAttachmentException("The file type does not match its contents");
                }
            }
            return mime;
        } catch (IOException exception) {
            throw new InvalidForumAttachmentException("The media file could not be inspected");
        }
    }

    private static boolean validWav(MultipartFile file) throws IOException {
        // Walk bounded RIFF chunks without decoding or allocating from claimed lengths.
        try (InputStream in = file.getInputStream()) {
            byte[] header = in.readNBytes(12);
            if (header.length != 12 || !ascii(header, 0, "RIFF") || !ascii(header, 8, "WAVE")) return false;
            long end = uint32(header, 4) + 8;
            if (end < 12 || end > file.getSize()) return false;
            long position = 12;
            boolean format = false, data = false;
            int chunks = 0;
            while (position < end) {
                if (++chunks > 4096 || end - position < 8) return false;
                byte[] chunk = in.readNBytes(8);
                if (chunk.length != 8) return false;
                long size = uint32(chunk, 4);
                long padded = size + (size & 1);
                position += 8;
                if (padded > end - position) return false;
                if (ascii(chunk, 0, "fmt ")) {
                    if (format || size < 16) return false;
                    byte[] fmt = in.readNBytes((int) Math.min(size, 40));
                    if (fmt.length != Math.min(size, 40)) return false;
                    int code = uint16(fmt, 0), channels = uint16(fmt, 2), alignment = uint16(fmt, 12);
                    long rate = uint32(fmt, 4), byteRate = uint32(fmt, 8);
                    int bits = uint16(fmt, 14);
                    if (code == 0 || channels < 1 || channels > 64 || rate < 1 || rate > 768000
                            || byteRate < 1 || alignment < 1) return false;
                    if (code == 0xfffe) {
                        if (size < 40 || uint16(fmt, 16) < 22) return false;
                        code = uint16(fmt, 24);
                        if (code == 0) return false;
                    }
                    if ((code == 1 || code == 3) && (bits < 8 || bits > 64 || bits % 8 != 0
                            || alignment != channels * (bits / 8) || byteRate != rate * alignment)) return false;
                    in.skipNBytes(padded - fmt.length);
                    format = true;
                } else {
                    if (ascii(chunk, 0, "data") && size > 0) data = true;
                    in.skipNBytes(padded);
                }
                position += padded;
            }
            return format && data;
        }
    }

    private static boolean ascii(byte[] bytes, int offset, String value) {
        for (int i = 0; i < value.length(); i++) if (bytes[offset + i] != value.charAt(i)) return false;
        return true;
    }

    private static int uint16(byte[] bytes, int offset) {
        return (bytes[offset] & 255) | ((bytes[offset + 1] & 255) << 8);
    }

    private static long uint32(byte[] bytes, int offset) {
        return Integer.toUnsignedLong(uint16(bytes, offset) | (uint16(bytes, offset + 2) << 16));
    }

    private static boolean hasAudioFrame(byte[] bytes, boolean aac) {
        for (int i = 0; i + 7 < bytes.length; i++) {
            int b = bytes[i + 1] & 255;
            int c = bytes[i + 2] & 255;
            if ((bytes[i] & 255) != 255 || (b & 0xe0) != 0xe0) continue;
            if (aac ? (b & 0xf6) == 0xf0 && ((c >> 2) & 15) < 13
                    : (b & 0x18) != 8 && (b & 6) != 0 && (c & 0xf0) != 0 && (c & 0xf0) != 0xf0 && (c & 12) != 12) return true;
        }
        return false;
    }

    private static boolean[] mp4Handlers(MultipartFile file) throws IOException {
        boolean audio = false, video = false;
        String overlap = "";
        try (InputStream in = file.getInputStream()) {
            byte[] block;
            while ((block = in.readNBytes(65536)).length != 0) {
                String chunk = overlap + new String(block, StandardCharsets.ISO_8859_1);
                audio |= java.util.regex.Pattern.compile("hdlr.{8}soun", java.util.regex.Pattern.DOTALL).matcher(chunk).find();
                video |= java.util.regex.Pattern.compile("hdlr.{8}vide", java.util.regex.Pattern.DOTALL).matcher(chunk).find();
                overlap = chunk.substring(Math.max(0, chunk.length() - 19));
            }
        }
        return new boolean[]{audio, video};
    }

    private static void validatePdf(MultipartFile file) throws IOException {
        java.nio.file.Path staging = java.nio.file.Files.createTempFile("study-pdf-inspection-", ".pdf");
        try {
            try (InputStream in = file.getInputStream()) {
                java.nio.file.Files.copy(in, staging, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            try (var read = new org.apache.pdfbox.io.RandomAccessReadBufferedFile(staging.toFile());
                 var document = new org.apache.pdfbox.pdfparser.PDFParser(read).parse(false)) {
                if (document.getNumberOfPages() < 1 || document.getNumberOfPages() > 10000) {
                    throw new InvalidForumAttachmentException("PDF must contain 1..10000 pages");
                }
            }
        } finally {
            FileRollback.delete(staging);
        }
    }
}
