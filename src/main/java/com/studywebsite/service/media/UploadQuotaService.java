package com.studywebsite.service.media;

import com.studywebsite.repository.*;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
public class UploadQuotaService {
    private final UserRepository users;
    private final ForumAttachmentRepository attachments;
    private final ResourceRepository materials;
    private final com.studywebsite.security.RequestLimits limits = new com.studywebsite.security.RequestLimits();
    @Value("${app.upload.user-quota-bytes:1073741824}") private long userLimit;
    @Value("${app.upload.global-quota-bytes:10737418240}") private long globalLimit;

    public void checkRate(Long userId) {
        limits.check("upload:" + userId, 30, Duration.ofHours(1));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    @SuppressWarnings("unchecked")
    public void reserve(Long userId, long bytes) {
        if (bytes <= 0) return;

        // Serialize quota decisions across application instances using a stable DB row.
        users.findFirstByOrderByIdAsc().orElseThrow(() -> new IllegalArgumentException("User not found"));
        Map<Long, Long> reserved = (Map<Long, Long>) TransactionSynchronizationManager.getResource(this);
        if (reserved == null) {
            reserved = new HashMap<>();
            TransactionSynchronizationManager.bindResource(this, reserved);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(UploadQuotaService.this);
                }
            });
        }
        long account = attachments.storedBytes(userId) + materials.storedBytes(userId) + reserved.getOrDefault(userId, 0L);
        long total = attachments.storedBytes(null) + materials.storedBytes(null) + reserved.values().stream().mapToLong(Long::longValue).sum();
        if (bytes > userLimit - account || bytes > globalLimit - total) {
            throw new InvalidForumAttachmentException("Media storage quota exceeded");
        }
        reserved.merge(userId, bytes, Long::sum);
    }
}
