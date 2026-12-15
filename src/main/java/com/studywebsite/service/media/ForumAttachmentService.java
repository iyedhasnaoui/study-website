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
        return storeForPost(post, files, null);
    }

    /**
     * Adds files to an existing post through the same checks as a new upload (type, magic bytes, inspector,
     * 50 MB, PDF re-render, virus scan). With {@code pending} they wait for review and stay unpublished.
     * At most five files count: the ones the post keeps plus the new ones.
     */
    @Transactional
    public List<ForumAttachment> addToPost(ForumPost post, List<MultipartFile> files, boolean pending) {
        if (files == null || files.isEmpty()) {
            throw new InvalidForumAttachmentException("Choose at least one file to attach");
        }
        long kept = post.getAttachments().stream().filter(attachment -> !attachment.isPendingRemove()).count();
        if (kept + files.size() > MAX_ATTACHMENTS_PER_CONTRIBUTION) {
            throw new InvalidForumAttachmentException("A contribution can contain at most five attachments");
        }
        List<ForumAttachment> added = storeForPost(post, files, pending ? ForumAttachment.PENDING_ADD : null);
        post.getAttachments().addAll(added);
        return added;
    }

    /**
     * Removes a file of the post. With {@code pending} a published file is only marked and stays public until
     * the edit is approved; a file uploaded with the pending edit is dropped right away. Otherwise it is deleted.
     */
    @Transactional
    public void removeFromPost(ForumPost post, Long attachmentId, boolean pending) {
        ForumAttachment attachment = attachmentOf(post, attachmentId);
        if (pending && !attachment.isPendingAdd()) {
            attachment.setRevisionState(ForumAttachment.PENDING_REMOVE);
            return;
        }
        post.getAttachments().remove(attachment);
        deleteFileAfterCommit(attachment.getStoredFilename());
    }

    /** Takes back a removal that is waiting for review. */
    @Transactional
    public void keepOnPost(ForumPost post, Long attachmentId) {
        ForumAttachment attachment = attachmentOf(post, attachmentId);
        if (!attachment.isPendingRemove()) return;
        if (post.getAttachments().stream().filter(file -> !file.isPendingRemove()).count()
                >= MAX_ATTACHMENTS_PER_CONTRIBUTION) {
            throw new InvalidForumAttachmentException("A contribution can contain at most five attachments");
        }
        attachment.setRevisionState(null);
    }

    /** Approval of a post edit: new files go public, removed ones are deleted. */
    public void publishPending(ForumPost post) {
        List<ForumAttachment> removed = post.getAttachments().stream().filter(ForumAttachment::isPendingRemove).toList();
        post.getAttachments().removeAll(removed);
        removed.forEach(attachment -> deleteFileAfterCommit(attachment.getStoredFilename()));
        post.getAttachments().forEach(attachment -> attachment.setRevisionState(null));
    }

    /** Rejection or withdrawal of a post edit: new files are deleted, removed ones stay published. */
    public void discardPending(ForumPost post) {
        List<ForumAttachment> added = post.getAttachments().stream().filter(ForumAttachment::isPendingAdd).toList();
        post.getAttachments().removeAll(added);
        added.forEach(attachment -> deleteFileAfterCommit(attachment.getStoredFilename()));
        post.getAttachments().forEach(attachment -> attachment.setRevisionState(null));
    }

    private ForumAttachment attachmentOf(ForumPost post, Long attachmentId) {
        return post.getAttachments().stream()
                .filter(attachment -> attachment.getId().equals(attachmentId))
                .findFirst()
                .orElseThrow(() -> new EntityNotFoundException("Forum attachment not found"));
    }

    private List<ForumAttachment> storeForPost(ForumPost post, List<MultipartFile> files, String revisionState) {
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
                        .revisionState(revisionState)
                        .build();
            }).toList();
            return attachmentRepository.saveAllAndFlush(attachments);
        } catch (RuntimeException exception) {
            storedFiles.forEach(stored -> safelyDelete(stored.storedFilename()));
            throw exception;
        }
    }

    /** The row goes with the transaction; the file only once it has committed, so a rollback keeps it. */
    private void deleteFileAfterCommit(String storedFilename) {
        FileRollback.afterCommit(() -> safelyDelete(storedFilename));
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
                || attachment.isPendingAdd()
                || (post.getModerationStatus() != null
                && post.getModerationStatus() != com.studywebsite.model.ModerationStatus.APPROVED)) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        return new AttachmentDownload(attachment, storageService.load(attachment.getStoredFilename()));
    }

    /**
     * Signed links for an attachment. Needs an account and a clean scan. Attachments of published posts are open
     * to everyone; those of unpublished posts (or added by an edit under review) only to their uploader and admins, who get no download link until approval.
     */
    @Transactional(readOnly = true)
    public FileAccessResponse fileAccess(Long attachmentId) {
        var principal = com.studywebsite.security.CurrentUser.find().orElse(null);
        ForumAttachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new EntityNotFoundException("Forum attachment not found"));
        // A valid attachment belongs to exactly one contribution; fail closed on orphaned or ambiguous records.
        if ((attachment.getPost() == null) == (attachment.getReply() == null)) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        ForumPost post = attachment.getPost() != null ? attachment.getPost() : attachment.getReply().getPost();
        // A file added by an edit under review is unpublished even on a published post.
        boolean published = post != null && !attachment.isPendingAdd() && (post.getModerationStatus() == null
                || post.getModerationStatus() == com.studywebsite.model.ModerationStatus.APPROVED);
        boolean admin = principal != null && principal.isAdmin();
        boolean uploader = principal != null && attachment.getAuthor() != null
                && java.util.Objects.equals(attachment.getAuthor().getId(), principal.userId());
        boolean authorsVisible = post != null && AuthorVisibility.isVisible(attachment.getAuthor(), principal)
                && (attachment.getReply() == null || AuthorVisibility.isVisible(attachment.getReply().getAuthor(), principal))
                && AuthorVisibility.isVisible(post.getAuthor(), principal);
        if (post == null || attachment.getScanStatus() != ScanStatus.CLEAN
                || !(admin || (authorsVisible && (published || uploader)))) {
            throw new EntityNotFoundException("Forum attachment not found");
        }
        Instant expires = fileUrlSigner.expiryFromNow();
        String download = published
                ? fileUrlSigner.url(FileUrlSigner.FORUM, attachmentId, FileUrlSigner.ATTACHMENT, expires) : null;
        return new FileAccessResponse(
                fileUrlSigner.url(FileUrlSigner.FORUM, attachmentId, FileUrlSigner.INLINE, expires), download, expires);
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
