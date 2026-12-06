package com.studywebsite.service.media;

/** The virus scanner could not give a verdict. Uploads fail closed: no verdict, no file. */
public class ScannerUnavailableException extends RuntimeException {
    public ScannerUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
