package com.studywebsite.service.media;

import com.studywebsite.model.ResourceType;
import com.studywebsite.service.LearningMaterialStorageService;
import com.studywebsite.support.MediaFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Files written during a transaction must disappear if that transaction does not commit. */
class UploadRollbackTest {
    @TempDir Path forumDirectory;
    @TempDir Path materialDirectory;

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void forumAttachmentIsDeletedOnRollbackAndKeptOnCommit() {
        ForumAttachmentStorageService service = new ForumAttachmentStorageService(forumDirectory.toString());
        service.initializeStorage();

        Path rolledBack = forumDirectory.resolve(inTransaction(TransactionSynchronization.STATUS_ROLLED_BACK,
                () -> service.store(pdf()).storedFilename()));
        Path committed = forumDirectory.resolve(inTransaction(TransactionSynchronization.STATUS_COMMITTED,
                () -> service.store(pdf()).storedFilename()));

        assertThat(rolledBack).doesNotExist();
        assertThat(committed).exists();
    }

    @Test
    void learningMaterialIsDeletedOnRollbackAndKeptOnCommit() {
        LearningMaterialStorageService service = new LearningMaterialStorageService();
        ReflectionTestUtils.setField(service, "uploadDirectory", materialDirectory.toString());

        Path rolledBack = Path.of(inTransaction(TransactionSynchronization.STATUS_ROLLED_BACK,
                () -> service.store(pdf(), ResourceType.PDF).path()));
        Path committed = Path.of(inTransaction(TransactionSynchronization.STATUS_COMMITTED,
                () -> service.store(pdf(), ResourceType.PDF).path()));

        assertThat(rolledBack).doesNotExist();
        assertThat(committed).exists();
    }

    @Test
    void rejectedContentIsNeverWritten() throws Exception {
        ForumAttachmentStorageService service = new ForumAttachmentStorageService(forumDirectory.toString());
        service.initializeStorage();
        MockMultipartFile forged = new MockMultipartFile("files", "song.mp3", "audio/mpeg",
                "not audio at all".repeat(64).getBytes());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.store(forged))
                .isInstanceOf(InvalidForumAttachmentException.class);
        try (var files = Files.list(forumDirectory)) {
            assertThat(files.count()).isZero();
        }
    }

    private static MockMultipartFile pdf() {
        return new MockMultipartFile("file", "notes.pdf", "application/pdf", MediaFixtures.pdf());
    }

    /** Runs {@code work} as if inside a transaction that then completes with {@code status}. */
    private static String inTransaction(int status, java.util.function.Supplier<String> work) {
        TransactionSynchronizationManager.initSynchronization();
        try {
            String result = work.get();
            for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCompletion(status);
            }
            return result;
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
