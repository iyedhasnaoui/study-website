package com.studywebsite.controller;

import com.studywebsite.dto.FileAccessResponse;
import com.studywebsite.service.media.ForumAttachmentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/forum/attachments")
public class ForumAttachmentController {

    private final ForumAttachmentService attachmentService;

    public ForumAttachmentController(ForumAttachmentService attachmentService) {
        this.attachmentService = attachmentService;
    }

    @GetMapping("/{attachmentId}/file-access")
    public FileAccessResponse getFileAccess(@PathVariable Long attachmentId) {
        return attachmentService.fileAccess(attachmentId);
    }
}
