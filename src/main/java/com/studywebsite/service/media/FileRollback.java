package com.studywebsite.service.media;

import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Keeps uploaded files consistent with the database rows that reference them. */
public final class FileRollback {

    /** Free space that must remain on the media volume after a file is written. */
    public static final long MINIMUM_HEADROOM_BYTES = 256L * 1024 * 1024;

    private FileRollback() {
    }

    /**
     * Deletes {@code path} if the surrounding transaction does not commit, so a failed save never
     * leaves an orphaned file behind. Outside a transaction this is a no-op; the caller cleans up.
     */
    public static void deleteUnlessCommitted(Path path) {
        onRollback(() -> delete(path));
    }

    /**
     * Runs {@code action} once the surrounding transaction has committed (for deleting files whose rows are
     * removed in it), or right away outside a transaction.
     */
    public static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    static void registerDirectory(Path directory) {
        onRollback(() -> deleteDirectory(directory));
    }

    private static void onRollback(Runnable cleanup) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) cleanup.run();
            }
        });
    }

    static void deleteDirectory(Path directory) {
        if (!Files.isDirectory(directory, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            delete(directory);
            return;
        }
        try (var paths = Files.walk(directory)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(FileRollback::delete);
        } catch (IOException | java.io.UncheckedIOException exception) {
            LoggerFactory.getLogger(FileRollback.class).error("Unable to remove abandoned PDF files; storage reconciliation is required", exception);
        }
    }

    /** Best-effort delete; a failure is logged because it leaves a file needing reconciliation. */
    public static void delete(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            LoggerFactory.getLogger(FileRollback.class)
                    .error("Unable to remove an abandoned upload; storage reconciliation is required", exception);
        }
    }

    /** Refuses a write that would leave less than {@link #MINIMUM_HEADROOM_BYTES} free on {@code root}'s volume. */
    public static void requireHeadroom(Path root, long incomingBytes) {
        try {
            if (Files.getFileStore(root).getUsableSpace() - incomingBytes < MINIMUM_HEADROOM_BYTES) {
                throw new InsufficientStorageException("Media storage is full. Please try again later.");
            }
        } catch (IOException exception) {
            throw new InsufficientStorageException("Media storage is unavailable. Please try again later.");
        }
    }
}
