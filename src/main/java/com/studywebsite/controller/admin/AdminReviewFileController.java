package com.studywebsite.controller.admin;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.service.media.PdfArtifacts;
import java.io.IOException;
import com.studywebsite.repository.ForumAttachmentRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.service.LearningMaterialStorageService;
import com.studywebsite.service.media.ForumAttachmentStorageService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * Lets administrators download files attached to content that is still awaiting review. The public
 * download routes keep hiding unpublished files; these routes are the only way to inspect them.
 * Uploaded bytes are untrusted, so they are always served as a sandboxed, non-cached download and
 * never rendered inline in the application's origin.
 */
@RestController
@RequestMapping("/api/admin/previews")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminReviewFileController {

    private final ForumAttachmentRepository attachments;
    private final ResourceRepository materials;
    private final ForumAttachmentStorageService forumStorage;
    private final LearningMaterialStorageService materialStorage;

    @GetMapping("/forum-files/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> forumFile(@PathVariable Long id) {
        ForumAttachment attachment = attachments.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Attachment not found"));
        return download(forumStorage.load(attachment.getStoredFilename()), attachment.getOriginalFilename());
    }

    @GetMapping("/material-files/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> materialFile(@PathVariable Long id) {
        com.studywebsite.model.Resource material = materials.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        return download(materialStorage.load(material.getPath()), material.getOriginalFilename());
    }

    /** The replacement file of a material edit under review. */
    @GetMapping("/material-files/{id}/pending")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> pendingMaterialFile(@PathVariable Long id) {
        com.studywebsite.model.Resource material = materials.findById(id)
                .filter(com.studywebsite.model.Resource::hasPendingFile)
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        return download(materialStorage.load(material.getPendingPath()), material.getPendingOriginalFilename());
    }

    @GetMapping("/forum-files/{id}/pages/{page}")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> forumPage(@PathVariable Long id, @PathVariable int page) throws IOException {
        var attachment = attachments.findById(id)
                .filter(file -> file.getScanStatus() == ScanStatus.CLEAN && PdfArtifacts.isRendered(file.getStoredFilename()))
                .orElseThrow(() -> new EntityNotFoundException("Attachment not found"));
        return preview(forumStorage.load(attachment.getStoredFilename()), page);
    }

    @GetMapping("/material-files/{id}/pages/{page}")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> materialPage(@PathVariable Long id, @PathVariable int page) throws IOException {
        var material = materials.findById(id)
                .filter(file -> file.getScanStatus() == ScanStatus.CLEAN && PdfArtifacts.isRendered(file.getPath()))
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        return preview(materialStorage.load(material.getPath()), page);
    }

    @GetMapping("/material-files/{id}/pending/pages/{page}")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> pendingMaterialPage(@PathVariable Long id, @PathVariable int page) throws IOException {
        var material = materials.findById(id)
                .filter(file -> file.hasPendingFile() && PdfArtifacts.isRendered(file.getPendingPath()))
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        return preview(materialStorage.load(material.getPendingPath()), page);
    }

    private ResponseEntity<Resource> preview(Resource document, int page) throws IOException {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.noStore())
                .header("X-Page-Count", Integer.toString(PdfArtifacts.pageCount(document)))
                .header(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, "X-Page-Count")
                .body(PdfArtifacts.page(document, page));
    }

    private ResponseEntity<Resource> download(Resource file, String filename) {
        String name = filename == null || filename.isBlank() ? "review-file" : filename;
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .header("Content-Security-Policy", "sandbox; default-src 'none'")
                .body(file);
    }
}
