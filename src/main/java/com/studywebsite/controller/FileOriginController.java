package com.studywebsite.controller;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.repository.ForumAttachmentRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.service.LearningMaterialStorageService;
import com.studywebsite.service.files.FileUrlSigner;
import com.studywebsite.service.media.ForumAttachmentStorageService;
import com.studywebsite.service.media.ThumbnailService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * Serves uploaded files on their own host. The link signature is the authorization (the access routes under /api
 * decide who gets one); files must also have passed the virus scan. Nothing here is reachable on the application host.
 */
@RestController
public class FileOriginController {
    private final FileUrlSigner signer;
    private final ResourceRepository materials;
    private final ForumAttachmentRepository attachments;
    private final LearningMaterialStorageService materialStorage;
    private final ForumAttachmentStorageService forumStorage;
    private final ThumbnailService thumbnails;
    private final String filesHost;

    public FileOriginController(
            FileUrlSigner signer,
            ResourceRepository materials,
            ForumAttachmentRepository attachments,
            LearningMaterialStorageService materialStorage,
            ForumAttachmentStorageService forumStorage,
            ThumbnailService thumbnails,
            @Value("${app.files.host:127.0.0.1}") String filesHost
    ) {
        this.signer = signer;
        this.materials = materials;
        this.attachments = attachments;
        this.materialStorage = materialStorage;
        this.forumStorage = forumStorage;
        this.thumbnails = thumbnails;
        this.filesHost = filesHost;
    }

    @GetMapping("/files/{kind}/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<org.springframework.core.io.Resource> file(
            @PathVariable String kind,
            @PathVariable long id,
            @RequestParam("d") String disposition,
            @RequestParam("exp") long expires,
            @RequestParam("sig") String signature,
            HttpServletRequest request
    ) {
        if (!filesHost.equalsIgnoreCase(request.getServerName())) return notFound();
        if (!signer.verify(kind, id, disposition, expires, signature)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        org.springframework.core.io.Resource resource;
        String contentType;
        String filename;
        if (FileUrlSigner.MATERIAL.equals(kind)) {
            Resource material = materials.findById(id).orElse(null);
            if (material == null || material.getScanStatus() != ScanStatus.CLEAN) return notFound();
            resource = materialStorage.load(material.getPath());
            contentType = material.getContentType();
            filename = material.getOriginalFilename();
        } else if (FileUrlSigner.MATERIAL_PENDING.equals(kind)) {
            // Replacement file of an edit under review (scanned before it was stored); gone once the edit is decided.
            Resource material = materials.findById(id).orElse(null);
            if (material == null || !material.hasPendingFile()) return notFound();
            resource = materialStorage.load(material.getPendingPath());
            contentType = material.getPendingContentType();
            filename = material.getPendingOriginalFilename();
        } else if (FileUrlSigner.FORUM.equals(kind)) {
            ForumAttachment attachment = attachments.findById(id).orElse(null);
            if (attachment == null || attachment.getScanStatus() != ScanStatus.CLEAN) return notFound();
            resource = forumStorage.load(attachment.getStoredFilename());
            contentType = attachment.getMimeType();
            filename = attachment.getOriginalFilename();
        } else if (FileUrlSigner.THUMB.equals(kind)) {
            Resource material = materials.findById(id).orElse(null);
            if (material == null || material.getScanStatus() != ScanStatus.CLEAN || material.getThumbnailFilename() == null) {
                return notFound();
            }
            resource = thumbnails.load(material.getThumbnailFilename());
            contentType = "image/jpeg";
            filename = "thumbnail.jpg";
        } else if (FileUrlSigner.THUMB_PENDING.equals(kind)) {
            Resource material = materials.findById(id).orElse(null);
            if (material == null || !material.hasPendingFile() || material.getPendingThumbnailFilename() == null) {
                return notFound();
            }
            resource = thumbnails.load(material.getPendingThumbnailFilename());
            contentType = "image/jpeg";
            filename = "thumbnail.jpg";
        } else {
            return notFound();
        }

        MediaType type;
        try {
            type = MediaType.parseMediaType(contentType);
        } catch (RuntimeException ignored) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        String name = filename == null || filename.isBlank() ? "file" : filename;
        ContentDisposition contentDisposition = (FileUrlSigner.ATTACHMENT.equals(disposition)
                ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(name, StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; object-src 'none'; sandbox")
                .header("Referrer-Policy", "no-referrer")
                .header("Cross-Origin-Resource-Policy", "cross-site")
                .body(resource);
    }

    private static <T> ResponseEntity<T> notFound() {
        return ResponseEntity.notFound().build();
    }
}
