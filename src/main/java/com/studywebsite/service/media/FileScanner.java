package com.studywebsite.service.media;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/** Virus scanning of uploaded content. */
public interface FileScanner {

    enum Verdict { CLEAN, INFECTED }

    /** Scans the stream. Throws IOException when no verdict could be obtained. */
    Verdict scan(InputStream content) throws IOException;

    /** Rejects an upload that is infected, or that could not be scanned. */
    default void requireClean(MultipartFile file) {
        Verdict verdict;
        try (InputStream input = file.getInputStream()) {
            verdict = scan(input);
        } catch (IOException exception) {
            throw new ScannerUnavailableException("Files cannot be scanned right now. Please try again later.", exception);
        }
        if (verdict == Verdict.INFECTED) {
            throw new MalwareDetectedException("The file was rejected by the virus scan");
        }
    }
}
