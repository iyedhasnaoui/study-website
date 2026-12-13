package com.studywebsite.controller;

import com.studywebsite.repository.*;
import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ForumAttachmentType;
import com.studywebsite.model.ResourceType;
import com.studywebsite.service.media.PdfArtifacts;
import java.io.IOException;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.service.*;
import com.studywebsite.service.media.ForumAttachmentStorageService;
import jakarta.persistence.EntityNotFoundException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/previews")
@RequiredArgsConstructor
public class AdminPreviewController {
    private final AdminGuard guard;
    private final ForumPostRepository posts;
    private final RoadmapRepository roadmaps;
    private final ResourceRepository materials;
    private final ForumAttachmentRepository attachments;
    private final RoadmapNodeService nodes;
    private final ForumAttachmentStorageService forumStorage;
    private final LearningMaterialStorageService materialStorage;

    public record FilePreview(String filename, String contentUrl, boolean pdf, int pageCount) {}
    public record StepPreview(Long id, Long parentId, String title, String content, Integer orderIndex) {}
    public record Preview(String title, String content, List<StepPreview> steps, List<FilePreview> files) {}

    @GetMapping("/{area}/{id}")
    @Transactional(readOnly=true)
    public ResponseEntity<Preview> preview(@AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable String area, @PathVariable Long id) throws IOException {
        guard.requireAdmin(principal == null ? null : principal.userId());
        Preview result;
        switch (area) {
            case "FORUM" -> {
                var post = posts.findById(id).orElseThrow(() -> new EntityNotFoundException("Post not found"));
                var files = new java.util.ArrayList<FilePreview>();
                for (ForumAttachment attachment : attachments.findByPost_IdOrderByCreatedAtAsc(id)) {
                    files.add(forumPreview(attachment));
                }
                result = new Preview(post.getTitle(), post.getContent(), List.of(), files);
            }
            case "ROADMAP" -> {
                var roadmap = roadmaps.findById(id).orElseThrow(() -> new EntityNotFoundException("Roadmap not found"));
                var steps = nodes.findByRoadmapId(id).stream().map(n -> new StepPreview(n.getId(),
                        n.getParentStep()==null ? null : n.getParentStep().getId(), n.getTitle(),n.getContent(),n.getOrderIndex())).toList();
                result = new Preview(roadmap.getTitle(),roadmap.getDescription(),steps,List.of());
            }
            case "LEARNING_MATERIAL" -> {
                var material = materials.findById(id).orElseThrow(() -> new EntityNotFoundException("Material not found"));
                result = new Preview(material.getTitle(),material.getDescription(),List.of(),
                        List.of(describeFile(material.getOriginalFilename(), "/api/admin/previews/material-files/" + id,
                                material.getType() == ResourceType.PDF, material.getPath(),
                                () -> materialStorage.load(material.getPath()))));
            }
            case "REPLY_ATTACHMENT" -> {
                var attachment = attachments.findById(id).filter(file -> file.getReply() != null)
                        .orElseThrow(() -> new EntityNotFoundException("Attachment not found"));
                result = new Preview(attachment.getOriginalFilename(), attachment.getReply().getContent(),
                        List.of(), List.of(forumPreview(attachment)));
            }
            default -> throw new EntityNotFoundException("Preview not found");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping("/forum-files/{id}")
    public ResponseEntity<org.springframework.core.io.Resource> forumFile(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal, @PathVariable Long id) {
        guard.requireAdmin(principal == null ? null : principal.userId());
        var attachment = attachments.findById(id).orElseThrow(() -> new EntityNotFoundException("Attachment not found"));
        if (attachment.getType() == ForumAttachmentType.PDF) throw new EntityNotFoundException("Use the PDF page preview");
        return file(forumStorage.load(attachment.getStoredFilename()),attachment.getOriginalFilename());
    }

    @GetMapping("/material-files/{id}")
    public ResponseEntity<org.springframework.core.io.Resource> materialFile(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal, @PathVariable Long id) {
        guard.requireAdmin(principal == null ? null : principal.userId());
        var material = materials.findById(id).orElseThrow(() -> new EntityNotFoundException("Material not found"));
        if (material.getType() == ResourceType.PDF) throw new EntityNotFoundException("Use the PDF page preview");
        return file(materialStorage.load(material.getPath()),material.getOriginalFilename());
    }

    @GetMapping("/forum-files/{id}/pages/{page}")
    public ResponseEntity<org.springframework.core.io.Resource> forumPage(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal, @PathVariable Long id,
            @PathVariable int page) throws IOException {
        guard.requireAdmin(principal == null ? null : principal.userId());
        var attachment = attachments.findById(id).orElseThrow(() -> new EntityNotFoundException("Attachment not found"));
        requireRendered(attachment.getType() == ForumAttachmentType.PDF, attachment.getStoredFilename());
        return image(forumStorage.load(attachment.getStoredFilename()), page);
    }

    @GetMapping("/material-files/{id}/pages/{page}")
    public ResponseEntity<org.springframework.core.io.Resource> materialPage(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal, @PathVariable Long id,
            @PathVariable int page) throws IOException {
        guard.requireAdmin(principal == null ? null : principal.userId());
        var material = materials.findById(id).orElseThrow(() -> new EntityNotFoundException("Material not found"));
        requireRendered(material.getType() == ResourceType.PDF, material.getPath());
        return image(materialStorage.load(material.getPath()), page);
    }

    private FilePreview forumPreview(ForumAttachment attachment) throws IOException {
        return describeFile(attachment.getOriginalFilename(), "/api/admin/previews/forum-files/" + attachment.getId(),
                attachment.getType() == ForumAttachmentType.PDF, attachment.getStoredFilename(),
                () -> forumStorage.load(attachment.getStoredFilename()));
    }

    private FilePreview describeFile(String filename, String url, boolean pdf, String storedPath,
            java.util.function.Supplier<org.springframework.core.io.Resource> document) throws IOException {
        int pages = pdf && PdfArtifacts.isRendered(storedPath) ? PdfArtifacts.pageCount(document.get()) : 0;
        return new FilePreview(filename, url, pdf, pages);
    }

    private void requireRendered(boolean pdf, String path) {
        if (!pdf || !PdfArtifacts.isRendered(path)) throw new EntityNotFoundException("PDF preview not found");
    }

    private ResponseEntity<org.springframework.core.io.Resource> image(
            org.springframework.core.io.Resource document, int pageNumber) throws IOException {
        var page = PdfArtifacts.page(document, pageNumber);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).contentLength(page.contentLength())
                .cacheControl(CacheControl.noStore()).body(page);
    }

    private ResponseEntity<org.springframework.core.io.Resource> file(org.springframework.core.io.Resource resource, String filename) {
        // Download untrusted bytes; never execute an uploaded document in the admin origin.
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment()
                        .filename(filename == null ? "review-file" : filename,StandardCharsets.UTF_8).build().toString())
                .header("Content-Security-Policy","sandbox; default-src 'none'")
                .body(resource);
    }
}
