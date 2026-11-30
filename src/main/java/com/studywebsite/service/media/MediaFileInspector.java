package com.studywebsite.service.media;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;

/**
 * Checks that an upload really contains the kind of media it claims to be, independent of the
 * client-supplied MIME type and filename, and returns the canonical MIME type to store.
 *
 * <p>These are bounded structural checks (headers, container boxes/chunks, frame sync, a full PDF
 * parse). They are not malware scanning, full decoding, or content disarm.
 */
public final class MediaFileInspector {

    public enum Category { PDF, AUDIO, VIDEO }

    private enum Container { PDF, WAV, MPEG_AUDIO, ADTS_AAC, OGG, WEBM, ISO_BMFF }

    private static final int HEAD_BYTES = 64 * 1024;
    private static final int MAX_PDF_PAGES = 10_000;

    private static final Map<String, Container> BY_EXTENSION = Map.ofEntries(
            Map.entry("pdf", Container.PDF),
            Map.entry("wav", Container.WAV),
            Map.entry("mp3", Container.MPEG_AUDIO),
            Map.entry("aac", Container.ADTS_AAC),
            Map.entry("ogg", Container.OGG), Map.entry("oga", Container.OGG), Map.entry("ogv", Container.OGG),
            Map.entry("webm", Container.WEBM),
            Map.entry("mp4", Container.ISO_BMFF), Map.entry("m4a", Container.ISO_BMFF),
            Map.entry("m4v", Container.ISO_BMFF), Map.entry("mov", Container.ISO_BMFF)
    );

    private static final Map<String, Container> BY_MIME = Map.ofEntries(
            Map.entry("application/pdf", Container.PDF),
            Map.entry("audio/wav", Container.WAV), Map.entry("audio/x-wav", Container.WAV),
            Map.entry("audio/wave", Container.WAV), Map.entry("audio/vnd.wave", Container.WAV),
            Map.entry("audio/mpeg", Container.MPEG_AUDIO), Map.entry("audio/mp3", Container.MPEG_AUDIO),
            Map.entry("audio/aac", Container.ADTS_AAC), Map.entry("audio/x-aac", Container.ADTS_AAC),
            Map.entry("audio/ogg", Container.OGG), Map.entry("video/ogg", Container.OGG),
            Map.entry("application/ogg", Container.OGG),
            Map.entry("audio/webm", Container.WEBM), Map.entry("video/webm", Container.WEBM),
            Map.entry("audio/mp4", Container.ISO_BMFF), Map.entry("audio/x-m4a", Container.ISO_BMFF),
            Map.entry("video/mp4", Container.ISO_BMFF), Map.entry("video/quicktime", Container.ISO_BMFF),
            Map.entry("video/x-m4v", Container.ISO_BMFF)
    );

    private MediaFileInspector() {
    }

    /**
     * @return the canonical MIME type of the verified content
     * @throws InvalidMediaFileException when the content does not match the expected category
     */
    public static String inspect(MultipartFile file, Category category) {
        if (file == null || file.isEmpty()) {
            throw new InvalidMediaFileException("Choose a non-empty file to upload");
        }
        String extension = extensionOf(file.getOriginalFilename());
        String declared = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT).strip();
        int parameters = declared.indexOf(';');
        if (parameters >= 0) declared = declared.substring(0, parameters).strip();
        Container container = BY_EXTENSION.getOrDefault(extension, BY_MIME.get(declared));
        if (container == null) {
            throw new InvalidMediaFileException("Only PDF, audio, and video files in supported formats are allowed");
        }

        try {
            return switch (container) {
                case PDF -> {
                    require(category == Category.PDF, category);
                    requirePdf(file);
                    yield "application/pdf";
                }
                case WAV -> {
                    require(category == Category.AUDIO && isValidWav(file), category);
                    yield "audio/wav";
                }
                case MPEG_AUDIO -> {
                    require(category == Category.AUDIO && hasMpegAudioFrames(file), category);
                    yield "audio/mpeg";
                }
                case ADTS_AAC -> {
                    require(category == Category.AUDIO && hasAdtsFrames(file), category);
                    yield "audio/aac";
                }
                case OGG -> {
                    String head = head(file);
                    boolean audio = head.contains("OpusHead") || head.contains("\u0001vorbis")
                            || head.contains("Speex   ") || head.contains("\u007fFLAC");
                    boolean video = head.contains("\u0080theora");
                    require(head.startsWith("OggS") && matchesCategory(category, audio, video), category);
                    yield category == Category.VIDEO ? "video/ogg" : "audio/ogg";
                }
                case WEBM -> {
                    byte[] bytes = headBytes(file);
                    String head = new String(bytes, StandardCharsets.ISO_8859_1);
                    boolean ebml = bytes.length >= 4 && (bytes[0] & 0xff) == 0x1a && (bytes[1] & 0xff) == 0x45
                            && (bytes[2] & 0xff) == 0xdf && (bytes[3] & 0xff) == 0xa3;
                    boolean audio = head.contains("A_OPUS") || head.contains("A_VORBIS");
                    boolean video = head.contains("V_VP8") || head.contains("V_VP9") || head.contains("V_AV1");
                    require(ebml && head.contains("webm") && matchesCategory(category, audio, video), category);
                    yield category == Category.VIDEO ? "video/webm" : "audio/webm";
                }
                case ISO_BMFF -> {
                    require(isIsoMedia(file, extension), category);
                    boolean[] handlers = isoHandlers(file);
                    require(matchesCategory(category, handlers[0], handlers[1]), category);
                    if (category == Category.VIDEO) yield extension.equals("mov") ? "video/quicktime" : "video/mp4";
                    yield "audio/mp4";
                }
            };
        } catch (IOException exception) {
            throw new InvalidMediaFileException("The file could not be inspected");
        }
    }

    private static boolean matchesCategory(Category category, boolean audio, boolean video) {
        return switch (category) {
            case AUDIO -> audio && !video;
            case VIDEO -> video;
            case PDF -> false;
        };
    }

    private static void require(boolean valid, Category category) {
        if (!valid) {
            throw new InvalidMediaFileException("The file does not contain valid "
                    + category.name().toLowerCase(Locale.ROOT).replace("pdf", "PDF") + " data");
        }
    }

    // ---- PDF ---------------------------------------------------------------------------------

    private static void requirePdf(MultipartFile file) throws IOException {
        byte[] head = headBytes(file, 8);
        if (!new String(head, StandardCharsets.ISO_8859_1).startsWith("%PDF-")) {
            throw new InvalidMediaFileException("The file does not contain valid PDF data");
        }
        // PDFBox needs random access; stage a private copy instead of buffering 50 MB in memory.
        Path staging = Files.createTempFile("upload-inspection-", ".pdf");
        try {
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, staging, StandardCopyOption.REPLACE_EXISTING);
            }
            try (PDDocument document = Loader.loadPDF(staging.toFile())) {
                int pages = document.getNumberOfPages();
                if (pages < 1 || pages > MAX_PDF_PAGES) {
                    throw new InvalidMediaFileException("A PDF must contain between 1 and " + MAX_PDF_PAGES + " pages");
                }
            } catch (InvalidMediaFileException exception) {
                throw exception;
            } catch (IOException exception) {
                // Malformed or password-protected documents cannot be reviewed and are rejected.
                throw new InvalidMediaFileException("The file does not contain valid PDF data");
            }
        } finally {
            FileRollback.delete(staging);
        }
    }

    // ---- WAV ---------------------------------------------------------------------------------

    /** Walks RIFF chunks without decoding and without allocating from attacker-supplied lengths. */
    private static boolean isValidWav(MultipartFile file) throws IOException {
        try (InputStream in = file.getInputStream()) {
            byte[] header = in.readNBytes(12);
            if (header.length != 12 || !ascii(header, 0, "RIFF") || !ascii(header, 8, "WAVE")) return false;
            long end = uint32(header, 4) + 8;
            if (end < 12 || end > file.getSize()) return false;
            long position = 12;
            boolean format = false;
            boolean data = false;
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
                    int read = (int) Math.min(size, 40);
                    byte[] fmt = in.readNBytes(read);
                    if (fmt.length != read) return false;
                    int code = uint16(fmt, 0);
                    int channels = uint16(fmt, 2);
                    long rate = uint32(fmt, 4);
                    long byteRate = uint32(fmt, 8);
                    int alignment = uint16(fmt, 12);
                    int bits = uint16(fmt, 14);
                    if (code == 0 || channels < 1 || channels > 64 || rate < 1 || rate > 768_000
                            || byteRate < 1 || alignment < 1) return false;
                    if (code == 0xfffe) { // WAVE_FORMAT_EXTENSIBLE: the real format is in the sub-format GUID
                        if (size < 40 || uint16(fmt, 16) < 22) return false;
                        code = uint16(fmt, 24);
                        if (code == 0) return false;
                    }
                    if ((code == 1 || code == 3) && (bits < 8 || bits > 64 || bits % 8 != 0
                            || alignment != channels * (bits / 8) || byteRate != rate * alignment)) return false;
                    in.skipNBytes(padded - read);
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

    // ---- MPEG audio (MP3) --------------------------------------------------------------------

    private static final int[][] MPEG_BITRATES = {
            {32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448}, // V1 layer I
            {32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384},    // V1 layer II
            {32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320},     // V1 layer III
            {32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256},    // V2/2.5 layer I
            {8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160}          // V2/2.5 layers II, III
    };
    private static final int[][] MPEG_SAMPLE_RATES = {
            {11025, 12000, 8000}, null, {22050, 24000, 16000}, {44100, 48000, 32000}
    };

    /** Requires two consecutive, mutually consistent frame headers after any ID3v2 tag. */
    private static boolean hasMpegAudioFrames(MultipartFile file) throws IOException {
        byte[] bytes = audioHead(file);
        for (int i = 0; i + 4 <= bytes.length; i++) {
            int length = mpegFrameLength(bytes, i);
            if (length <= 0 || i + length + 4 > bytes.length) continue;
            int next = mpegFrameLength(bytes, i + length);
            if (next > 0 && (bytes[i + 1] & 0xfe) == (bytes[i + length + 1] & 0xfe)
                    && (bytes[i + 2] & 0x0c) == (bytes[i + length + 2] & 0x0c)) {
                return true;
            }
        }
        return false;
    }

    private static int mpegFrameLength(byte[] b, int i) {
        int b1 = b[i + 1] & 0xff;
        int b2 = b[i + 2] & 0xff;
        if ((b[i] & 0xff) != 0xff || (b1 & 0xe0) != 0xe0) return -1;
        int version = (b1 >> 3) & 3;  // 0 = 2.5, 1 = reserved, 2 = 2, 3 = 1
        int layer = (b1 >> 1) & 3;    // 1 = III, 2 = II, 3 = I
        int bitrateIndex = b2 >> 4;
        int rateIndex = (b2 >> 2) & 3;
        if (version == 1 || layer == 0 || bitrateIndex == 0 || bitrateIndex == 15 || rateIndex == 3) return -1;
        int table = version == 3 ? 3 - layer : (layer == 3 ? 3 : 4);
        int bitrate = MPEG_BITRATES[table][bitrateIndex - 1] * 1000;
        int sampleRate = MPEG_SAMPLE_RATES[version][rateIndex];
        int padding = (b2 >> 1) & 1;
        if (layer == 3) return (12 * bitrate / sampleRate + padding) * 4;
        if (layer == 1 && version != 3) return 72 * bitrate / sampleRate + padding;
        return 144 * bitrate / sampleRate + padding;
    }

    // ---- ADTS AAC ----------------------------------------------------------------------------

    private static boolean hasAdtsFrames(MultipartFile file) throws IOException {
        byte[] bytes = audioHead(file);
        for (int i = 0; i + 7 <= bytes.length; i++) {
            int length = adtsFrameLength(bytes, i);
            if (length <= 0 || i + length + 7 > bytes.length) continue;
            if (adtsFrameLength(bytes, i + length) > 0) return true;
        }
        return false;
    }

    private static int adtsFrameLength(byte[] b, int i) {
        if ((b[i] & 0xff) != 0xff || (b[i + 1] & 0xf6) != 0xf0) return -1; // sync + layer 00
        if (((b[i + 2] >> 2) & 0x0f) >= 13) return -1;                      // sampling frequency index
        int length = ((b[i + 3] & 0x03) << 11) | ((b[i + 4] & 0xff) << 3) | ((b[i + 5] & 0xe0) >> 5);
        return length >= 7 ? length : -1;
    }

    /** The first 64 KiB of audio after skipping a leading ID3v2 tag, if present. */
    private static byte[] audioHead(MultipartFile file) throws IOException {
        byte[] head = headBytes(file, 10);
        long skip = 0;
        if (head.length == 10 && head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
            skip = 10;
            for (int i = 6; i < 10; i++) skip += (long) (head[i] & 0x7f) << (7 * (9 - i));
            if ((head[5] & 0x10) != 0) skip += 10; // footer present
        }
        if (skip >= file.getSize()) return new byte[0];
        try (InputStream in = file.getInputStream()) {
            in.skipNBytes(skip);
            return in.readNBytes(HEAD_BYTES);
        }
    }

    // ---- ISO base media (MP4 / M4A / MOV) ----------------------------------------------------

    private static boolean isIsoMedia(MultipartFile file, String extension) throws IOException {
        byte[] head = headBytes(file, 12);
        if (head.length < 12) return false;
        String type = new String(head, 4, 4, StandardCharsets.ISO_8859_1);
        if (type.equals("ftyp")) return true;
        // Older QuickTime files may start directly with these top-level atoms.
        return extension.equals("mov") && (type.equals("moov") || type.equals("mdat")
                || type.equals("wide") || type.equals("free") || type.equals("skip"));
    }

    /**
     * Streams the whole file looking for track handler boxes ("hdlr" + version/flags + pre_defined +
     * handler type). The movie box may sit at the end of the file, so the scan is not limited to the head.
     */
    private static boolean[] isoHandlers(MultipartFile file) throws IOException {
        boolean audio = false;
        boolean video = false;
        final int overlap = 15;
        byte[] buffer = new byte[HEAD_BYTES + overlap];
        int carried = 0;
        try (InputStream in = file.getInputStream()) {
            while (true) {
                int read = in.readNBytes(buffer, carried, HEAD_BYTES);
                if (read == 0) break;
                int available = carried + read;
                for (int i = 0; i + 16 <= available; i++) {
                    if (buffer[i] == 'h' && buffer[i + 1] == 'd' && buffer[i + 2] == 'l' && buffer[i + 3] == 'r') {
                        audio |= ascii(buffer, i + 12, "soun");
                        video |= ascii(buffer, i + 12, "vide");
                    }
                }
                if (audio && video) break;
                carried = Math.min(overlap, available);
                System.arraycopy(buffer, available - carried, buffer, 0, carried);
            }
        }
        return new boolean[]{audio, video};
    }

    // ---- helpers -----------------------------------------------------------------------------

    private static String head(MultipartFile file) throws IOException {
        return new String(headBytes(file), StandardCharsets.ISO_8859_1);
    }

    private static byte[] headBytes(MultipartFile file) throws IOException {
        return headBytes(file, HEAD_BYTES);
    }

    private static byte[] headBytes(MultipartFile file, int length) throws IOException {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(length);
        }
    }

    private static String extensionOf(String filename) {
        if (filename == null) return "";
        String name = filename.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean ascii(byte[] bytes, int offset, String value) {
        if (offset + value.length() > bytes.length) return false;
        for (int i = 0; i < value.length(); i++) {
            if (bytes[offset + i] != value.charAt(i)) return false;
        }
        return true;
    }

    private static int uint16(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) | ((bytes[offset + 1] & 0xff) << 8);
    }

    private static long uint32(byte[] bytes, int offset) {
        return Integer.toUnsignedLong(uint16(bytes, offset) | (uint16(bytes, offset + 2) << 16));
    }
}
