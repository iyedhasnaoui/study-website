package com.studywebsite.dto;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ForumAttachmentType;

import java.time.LocalDateTime;

public record ForumAttachmentResponseDto(
        Long id,
        String filename,
        String mimeType,
        ForumAttachmentType type,
        Long sizeBytes,
        LocalDateTime createdAt,
        /** PENDING_ADD / PENDING_REMOVE while an edit under review changes the file; only shown to its author. */
        String revisionState
) {
    public static ForumAttachmentResponseDto from(ForumAttachment attachment) {
        return from(attachment, false);
    }

    public static ForumAttachmentResponseDto from(ForumAttachment attachment, boolean withRevisionState) {
        return new ForumAttachmentResponseDto(
                attachment.getId(),
                attachment.getOriginalFilename(),
                attachment.getMimeType(),
                attachment.getType(),
                attachment.getSizeBytes(),
                attachment.getCreatedAt(),
                withRevisionState ? attachment.getRevisionState() : null
        );
    }
}
