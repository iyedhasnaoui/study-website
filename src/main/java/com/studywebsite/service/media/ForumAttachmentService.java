package com.studywebsite.service.media;

import com.studywebsite.dto.FileAccessResponse;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.security.AuthorVisibility;
import com.studywebsite.service.files.FileUrlSigner;
import java.time.Instant;
import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ForumReply;
import com.studywebsite.repository.ForumAttachmentRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;

@Service
public class ForumAttachmentService {

    public static final int MAX_ATTACHMENTS_PER_CONTRIBUTION = 5;

    private final ForumAttachmentRepository attachmentRepository;
    private final ForumAttachmentStorageService storageService;
    private final FileScanner fileScanner;
    private final FileUrlSigner fileUrlSigner;

    public ForumAttachmentService(
            ForumAttachmentRepository attachmentRepository,
            ForumAttachmentStorageService storageService,
            FileScanner fileScanner,
            FileUrlSigner fileUrlSigner
    ) {
        this.attachmentRepository = attachmentRepository;
        this.storageService = storageService;
        this.fileScanner = fileScanner;
        this.fileUrlSigner = fileUrlSigner;
    }

    @Transactional
    public List<ForumAttachment> attachToPost(ForumPost post, List<MultipartFile> files) {
        validateFileCount(files);
        if (files == null || files.isEmpty()) return List.of();

        List<ForumAttachmentStorageService.StoredFile> storedFiles = new ArrayList<>();
        try {
            List<ForumAttachment> attachments = files.stream().map(file -> {
                ForumAttachmentStorageService.StoredFile stored = storageService.store(file);
                storedFiles.add(stored);
                fileScanner.requireClean(file);
                return ForumAttachment.builder()
                        .post(post)
                        .author(post.getAuthor())
                        .originalFilename(stored.originalFilename())
                        .storedFilename(stored.storedFilename())
                        .mimeType(stored.mimeType())
                        .type(stored.type())
                        .sizeBytes(stored.sizeBytes())
                        .scanStatus(ScanStatus.CLEAN)
                        .build();
            }).toList();
            return attachmentRepository.saveAllAndFlush(attachments);
        } catch (RuntimeException exception) {
            storedFiles.forEach(stored -> safelyDelete(stored.storedFilename()));
            throw exception;
        }
    }

    @Transactional
    public List<ForumAttachment> attachToReply(ForumReply reply, List<MultipartFile> files) {
        validateFileCount(files);
        if (files == null || files.isEmpty()) return List.of();

        List<ForumAttachmentStorageService.StoredFile> storedFiles = new ArrayList<>();
        try {
            List<ForumAttachment> attachments = files.stream().map(file -> {
                ForumAttachmentStorageService.StoredFile stored = storageService.store(file);
                storedFiles.add(stored);
                fileScanner.requireClean(file);
                return ForumAttachment.builder()
                        .reply(reply)
                        .author(reply.getAuthor())
                        .originalFilename(stored.originalFilename())
                        .storedFilename(stored.storedFilename())
                        .mimeType(stored.mimeType())
                        .type(stored.type())
                        .sizeBytes(stored.sizeBytes())
                        .scanStatus(ScanStatus.CLEAN)
                        .build();
            }).toList();
            return attachmentRepository.saveAllAndFlush(attachments);
        } catch (RuntimeException exception) {
            storedFiles.forEach(stored -> safelyDelete(stored.storedFilename()));
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    public AttachmentDownload loadForDownload(Long attachmentId) {
        ForumAttachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new EntityNotFoundException("Forum attachment not found"));
        // A valid attachment belongs to exactly one contribution. Fail closed on orphaned or ambiguous
        // records instead of picking a parent whose visibility may not apply to this file.
        if ((attachment.getPost() == null) == (attachment.getReply() == null)) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        ForumPost post = attachment.getPost() != null ? attachment.getPost() : attachment.getReply().getPost();
        if (!AuthorVisibility.isVisible(attachment.getAuthor())
                || (attachment.getReply() != null
                    && !AuthorVisibility.isVisible(attachment.getReply().getAuthor()))
                || post == null || !AuthorVisibility.isVisible(post.getAuthor())
                || (post.getModerationStatus() != null
                && post.getModerationStatus() != com.studywebsite.model.ModerationStatus.APPROVED)) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        return new AttachmentDownload(attachment, storageService.load(attachment.getStoredFilename()));
    }

    /** Signed links for an attachment: same visibility as the download route, a clean scan, and an account (checked in the route). */
    @Transactional(readOnly = true)
    public FileAccessResponse fileAccess(Long attachmentId) {
        ForumAttachment attachment = loadForDownload(attachmentId).metadata();
        if (attachment.getScanStatus() != ScanStatus.CLEAN) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        Instant expires = fileUrlSigner.expiryFromNow();
        return new FileAccessResponse(
                fileUrlSigner.url(FileUrlSigner.FORUM, attachmentId, FileUrlSigner.INLINE, expires),
                fileUrlSigner.url(FileUrlSigner.FORUM, attachmentId, FileUrlSigner.ATTACHMENT, expires),
                expires);
    }

    @Transactional
    public void deleteForPostTree(Long postId) {
        deleteAttachments(attachmentRepository.findByPost_IdOrReply_Post_Id(postId, postId));
    }

    @Transactional
    public void deleteForReply(Long replyId) {
        deleteAttachments(attachmentRepository.findByReply_IdOrderByCreatedAtAsc(replyId));
    }

    private void deleteAttachments(List<ForumAttachment> attachments) {
        attachments.forEach(attachment -> storageService.delete(attachment.getStoredFilename()));
        attachmentRepository.deleteAll(attachments);
    }

    private void validateFileCount(List<MultipartFile> files) {
        if (files != null && files.size() > MAX_ATTACHMENTS_PER_CONTRIBUTION) {
            throw new InvalidForumAttachmentException("A contribution can contain at most five attachments");
        }
    }

    private void safelyDelete(String storedFilename) {
        try {
            storageService.delete(storedFilename);
        } catch (RuntimeException ignored) {
            // Preserve the original upload/database failure.
        }
    }

    public record AttachmentDownload(ForumAttachment metadata, Resource resource) {
    }
}
