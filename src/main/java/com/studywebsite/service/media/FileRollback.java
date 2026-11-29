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
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) delete(path);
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
}
