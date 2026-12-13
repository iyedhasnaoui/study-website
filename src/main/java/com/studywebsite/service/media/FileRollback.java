package com.studywebsite.service.media;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class FileRollback {
    private FileRollback() {}

    public static void register(Path path) {
        onRollback(() -> delete(path));
    }

    static void registerDirectory(Path directory) {
        onRollback(() -> deleteDirectory(directory));
    }

    private static void onRollback(Runnable cleanup) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) cleanup.run();
                }
            });
        }
    }

    public static void delete(Path path) {
        try { Files.deleteIfExists(path); }
        catch (IOException exception) {
            LoggerFactory.getLogger(FileRollback.class).error("Unable to remove an abandoned upload; storage reconciliation is required", exception);
        }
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
}
