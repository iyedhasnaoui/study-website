package com.studywebsite.repository;

import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.RoadmapNodeVouch;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RoadmapNodeVouchRepository extends JpaRepository<RoadmapNodeVouch, Long> {

    @EntityGraph(attributePaths = {"voucher"})
    List<RoadmapNodeVouch> findByNode_IdInOrderByCreatedAtAsc(Collection<Long> nodeIds);

    @EntityGraph(attributePaths = {"voucher", "node", "node.roadmap", "node.roadmap.author"})
    List<RoadmapNodeVouch> findByStatusOrderByCreatedAtAsc(ModerationStatus status);

    @EntityGraph(attributePaths = {"voucher", "node", "node.roadmap", "node.roadmap.author"})
    Optional<RoadmapNodeVouch> findWithNodeById(Long id);

    Optional<RoadmapNodeVouch> findByNode_IdAndVoucher_Id(Long nodeId, Long voucherId);
}
