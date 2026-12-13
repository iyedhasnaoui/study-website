package com.studywebsite.service.media;

/** Raised when accepting an upload would leave the media volume without its safety headroom. */
public class InsufficientStorageException extends RuntimeException {
    public InsufficientStorageException(String message) {
        super(message);
    }
}
