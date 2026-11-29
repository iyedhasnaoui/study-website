package com.studywebsite.repository;

import com.studywebsite.model.Roadmap;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface RoadmapRepository extends JpaRepository<Roadmap, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Roadmap> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from Roadmap r where r.id = :id")
    java.util.Optional<Roadmap> lockById(@org.springframework.data.repository.query.Param("id") Long id);
    List<Roadmap> findByAuthor_Id(Long authorId);
    List<Roadmap> findByTitleContainingIgnoreCase(String titlePart);
}

