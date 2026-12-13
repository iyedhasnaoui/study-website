package com.studywebsite.service.media;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.repository.ForumAttachmentRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.service.LearningMaterialStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Scans uploads that predate scanning. Until a file has a CLEAN verdict nobody can fetch it, so this runs at startup in
 * the background. It is idempotent: only rows without a scan status are touched, and it retries while clamd starts up.
 */
@Component
@ConditionalOnProperty(name = "app.files.backfill-on-startup", havingValue = "true", matchIfMissing = true)
public class FileBackfillRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(FileBackfillRunner.class);
    private static final int ATTEMPTS = 30;
    private static final long RETRY_DELAY_MS = 30_000;

    private final ResourceRepository materials;
    private final ForumAttachmentRepository attachments;
    private final LearningMaterialStorageService materialStorage;
    private final ForumAttachmentStorageService forumStorage;
    private final FileScanner scanner;
    private final ThumbnailService thumbnails;

    public FileBackfillRunner(ResourceRepository materials, ForumAttachmentRepository attachments,
                              LearningMaterialStorageService materialStorage, ForumAttachmentStorageService forumStorage,
                              FileScanner scanner, ThumbnailService thumbnails) {
        this.materials = materials;
        this.attachments = attachments;
        this.materialStorage = materialStorage;
        this.forumStorage = forumStorage;
        this.scanner = scanner;
        this.thumbnails = thumbnails;
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread thread = new Thread(this::backfillWithRetries, "file-scan-backfill");
        thread.setDaemon(true);
        thread.start();
    }

    private void backfillWithRetries() {
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            if (backfill()) return;
            try {
                Thread.sleep(RETRY_DELAY_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        log.warn("Some uploads are still unscanned; they stay unavailable until the next start with clamd reachable.");
    }

    /** One pass. Returns false when the scanner could not be reached, so the caller retries later. */
    boolean backfill() {
        try {
            for (Resource material : materials.findByScanStatusIsNull()) {
                material.setScanStatus(verdict(material.getPath() == null ? null : () -> materialStorage.load(material.getPath()).getFile().toPath()));
                materials.save(material);
            }
            for (ForumAttachment attachment : attachments.findByScanStatusIsNull()) {
                attachment.setScanStatus(verdict(() -> forumStorage.load(attachment.getStoredFilename()).getFile().toPath()));
                attachments.save(attachment);
            }
            backfillThumbnails();
            return true;
        } catch (IOException unreachable) {
            log.warn("Virus scanner not reachable; will retry: {}", unreachable.getMessage());
            return false;
        }
    }

    /** Thumbnails for clean PDFs that have none. A PDF that cannot be rendered is simply retried at the next start. */
    private void backfillThumbnails() {
        for (Resource material : materials.findByTypeAndScanStatusAndThumbnailFilenameIsNull(ResourceType.PDF, ScanStatus.CLEAN)) {
            try {
                String thumbnail = thumbnails.generate(materialStorage.load(material.getPath()).getFile().toPath());
                if (thumbnail != null) {
                    material.setThumbnailFilename(thumbnail);
                    materials.save(material);
                }
            } catch (RuntimeException skipped) {
                log.warn("No thumbnail for material {}: {}", material.getId(), skipped.toString());
            }
        }
    }

    private interface FileLocator {
        Path locate() throws IOException;
    }

    /** FAILED for a missing file or a scan that found malware, CLEAN otherwise; IOException means "no scanner". */
    private ScanStatus verdict(FileLocator locator) throws IOException {
        Path path;
        try {
            if (locator == null) return ScanStatus.FAILED;
            path = locator.locate();
        } catch (RuntimeException | IOException missing) {
            return ScanStatus.FAILED;
        }
        if (!Files.isRegularFile(path)) return ScanStatus.FAILED;
        try (InputStream input = Files.newInputStream(path)) {
            return scanner.scan(input) == FileScanner.Verdict.CLEAN ? ScanStatus.CLEAN : ScanStatus.INFECTED;
        }
    }
}
