package com.studywebsite.repository;

import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ResourceRepository extends JpaRepository<Resource, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Resource> {
    @org.springframework.data.jpa.repository.Query("select coalesce(sum(a.sizeBytes),0) from Resource a where (:userId is null or a.author.id = :userId)")
    long storedBytes(@org.springframework.data.repository.query.Param("userId") Long userId);
    List<Resource> findByType(ResourceType type);
    List<Resource> findByAuthor_Id(Long authorId);
}

