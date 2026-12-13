package com.studywebsite.service.media;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ForumAttachmentType;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ForumReply;
import com.studywebsite.model.ModerationStatus;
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
    @org.springframework.beans.factory.annotation.Autowired
    private UploadQuotaService uploadQuotaService;

    public ForumAttachmentService(
            ForumAttachmentRepository attachmentRepository,
            ForumAttachmentStorageService storageService
    ) {
        this.attachmentRepository = attachmentRepository;
        this.storageService = storageService;
    }

    @Transactional
    public List<ForumAttachment> attachToPost(ForumPost post, List<MultipartFile> files) {
        validateFileCount(files);
        if (files == null || files.isEmpty()) return List.of();

        uploadQuotaService.checkRate(post.getAuthor().getId());

        List<ForumAttachmentStorageService.StoredFile> storedFiles = new ArrayList<>();
        try {
            List<ForumAttachment> attachments = files.stream().map(file -> {
                ForumAttachmentStorageService.StoredFile stored = storageService.store(file);
                storedFiles.add(stored);
                return ForumAttachment.builder()
                        .post(post)
                        .author(post.getAuthor())
                        .originalFilename(stored.originalFilename())
                        .storedFilename(stored.storedFilename())
                        .mimeType(stored.mimeType())
                        .type(stored.type())
                        .sizeBytes(stored.sizeBytes())
                        .build();
            }).toList();
            uploadQuotaService.reserve(attachments.get(0).getAuthor().getId(),
                    attachments.stream().mapToLong(ForumAttachment::getSizeBytes).sum());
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
        uploadQuotaService.checkRate(reply.getAuthor().getId());

        List<ForumAttachmentStorageService.StoredFile> storedFiles = new ArrayList<>();
        try {
            List<ForumAttachment> attachments = files.stream().map(file -> {
                ForumAttachmentStorageService.StoredFile stored = storageService.store(file);
                storedFiles.add(stored);
                return ForumAttachment.builder()
                        .reply(reply)
                        .moderationStatus(ModerationStatus.PENDING)
                        .author(reply.getAuthor())
                        .originalFilename(stored.originalFilename())
                        .storedFilename(stored.storedFilename())
                        .mimeType(stored.mimeType())
                        .type(stored.type())
                        .sizeBytes(stored.sizeBytes())
                        .build();
            }).toList();
            uploadQuotaService.reserve(attachments.get(0).getAuthor().getId(),
                    attachments.stream().mapToLong(ForumAttachment::getSizeBytes).sum());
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
        // A valid attachment belongs to exactly one contribution. Fail closed for
        // orphaned/ambiguous records instead of choosing a potentially public parent.
        if ((attachment.getPost() == null) == (attachment.getReply() == null)) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        ForumPost post = attachment.getPost() != null
                ? attachment.getPost()
                : attachment.getReply().getPost();
        if (post == null || (post.getModerationStatus() != null
                && post.getModerationStatus() != ModerationStatus.APPROVED)) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        if ((attachment.getReply() != null && attachment.getModerationStatus() != ModerationStatus.APPROVED)
                || (attachment.getType() == ForumAttachmentType.PDF && !PdfArtifacts.isRendered(attachment.getStoredFilename()))) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        return new AttachmentDownload(attachment, storageService.load(attachment.getStoredFilename()));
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
