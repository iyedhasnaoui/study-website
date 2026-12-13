package com.studywebsite.service.media;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.repository.ForumAttachmentRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.service.LearningMaterialStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FileBackfillRunnerTest {
    @TempDir Path dir;

    private final ResourceRepository materials = mock(ResourceRepository.class);
    private final ForumAttachmentRepository attachments = mock(ForumAttachmentRepository.class);
    private final LearningMaterialStorageService materialStorage = mock(LearningMaterialStorageService.class);
    private final ForumAttachmentStorageService forumStorage = mock(ForumAttachmentStorageService.class);
    private final FileScanner scanner = mock(FileScanner.class);
    private final ThumbnailService thumbnails = mock(ThumbnailService.class);
    private final FileBackfillRunner runner = new FileBackfillRunner(materials, attachments, materialStorage, forumStorage, scanner, thumbnails);

    @Test
    void scansLegacyRowsAndMakesMissingThumbnails() throws Exception {
        Path pdf = Files.write(dir.resolve("a.pdf"), "x".getBytes());
        Resource unscanned = Resource.builder().type(ResourceType.PDF).path(pdf.toString()).build();
        Resource missing = Resource.builder().type(ResourceType.PDF).path(dir.resolve("gone.pdf").toString()).build();
        Resource infected = Resource.builder().type(ResourceType.PDF).path(pdf.toString()).build();
        when(materials.findByScanStatusIsNull()).thenReturn(List.of(unscanned, missing, infected));
        when(materialStorage.load(pdf.toString())).thenReturn(new FileSystemResource(pdf));
        when(materialStorage.load(missing.getPath())).thenThrow(new IllegalArgumentException("Material file not found"));
        when(scanner.scan(any())).thenReturn(FileScanner.Verdict.CLEAN, FileScanner.Verdict.INFECTED);
        when(attachments.findByScanStatusIsNull()).thenReturn(List.of());
        Resource needsThumbnail = Resource.builder().type(ResourceType.PDF).path(pdf.toString()).scanStatus(ScanStatus.CLEAN).build();
        when(materials.findByTypeAndScanStatusAndThumbnailFilenameIsNull(ResourceType.PDF, ScanStatus.CLEAN)).thenReturn(List.of(needsThumbnail));
        when(thumbnails.generate(pdf)).thenReturn("t.jpg");

        assertThat(runner.backfill()).isTrue();

        assertThat(unscanned.getScanStatus()).isEqualTo(ScanStatus.CLEAN);
        assertThat(infected.getScanStatus()).isEqualTo(ScanStatus.INFECTED);
        assertThat(missing.getScanStatus()).isEqualTo(ScanStatus.FAILED);
        assertThat(needsThumbnail.getThumbnailFilename()).isEqualTo("t.jpg");
    }

    @Test
    void leavesRowsUnscannedWhileTheScannerIsDown() throws Exception {
        Path file = Files.write(dir.resolve("a.pdf"), "x".getBytes());
        ForumAttachment attachment = ForumAttachment.builder().storedFilename("a.pdf").build();
        when(materials.findByScanStatusIsNull()).thenReturn(List.of());
        when(attachments.findByScanStatusIsNull()).thenReturn(List.of(attachment));
        when(forumStorage.load("a.pdf")).thenReturn(new FileSystemResource(file));
        when(scanner.scan(any())).thenThrow(new IOException("clamd down"));

        assertThat(runner.backfill()).isFalse();

        assertThat(attachment.getScanStatus()).isNull();
        verify(attachments, never()).save(any());
        verifyNoInteractions(thumbnails);
    }
}
