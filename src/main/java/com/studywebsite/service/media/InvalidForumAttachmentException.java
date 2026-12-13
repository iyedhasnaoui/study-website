package com.studywebsite.service.media;

public class InvalidForumAttachmentException extends RuntimeException {
    public InvalidForumAttachmentException(String message) {
        super(message);
    }

    public InvalidForumAttachmentException(String message, Throwable cause) {
        super(message, cause);
    }
}
