package com.studywebsite.service.media;

/** Raised when an upload's content does not match the media type it claims to be. */
public class InvalidMediaFileException extends RuntimeException {
    public InvalidMediaFileException(String message) {
        super(message);
    }
}
