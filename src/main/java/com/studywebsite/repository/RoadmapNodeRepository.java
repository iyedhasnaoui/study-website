package com.studywebsite.repository;

import com.studywebsite.model.RoadmapNode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RoadmapNodeRepository extends JpaRepository<RoadmapNode, Long> {
    List<RoadmapNode> findByRoadmap_IdOrderByOrderIndexAscIdAsc(Long roadmapId, org.springframework.data.domain.Pageable pageable);
    List<RoadmapNode> findByRoadmap_Id(Long roadmapId);
    List<RoadmapNode> findByRoadmap_IdOrderByOrderIndexAscIdAsc(Long roadmapId);
    List<RoadmapNode> findByParentStep_Id(Long parentId);
    List<RoadmapNode> findByParentStep_IdOrderByOrderIndexAscIdAsc(Long parentId);
}
