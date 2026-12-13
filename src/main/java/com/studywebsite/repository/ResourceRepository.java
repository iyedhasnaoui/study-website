package com.studywebsite.repository;

import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.ScanStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ResourceRepository extends JpaRepository<Resource, Long> {
    // Serialize withdrawal and review decisions for materials, which have no optimistic version.
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Resource> findForModerationById(Long id);

    List<Resource> findByType(ResourceType type);
    List<Resource> findByAuthor_Id(Long authorId);
    List<Resource> findByScanStatusIsNull();
    List<Resource> findByTypeAndScanStatusAndThumbnailFilenameIsNull(ResourceType type, ScanStatus scanStatus);
}

