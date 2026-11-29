package com.studywebsite.service;

import com.studywebsite.model.RoadmapNode;
import com.studywebsite.repository.RoadmapNodeRepository;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.ModerationStatus;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RoadmapNodeService {
    private final RoadmapNodeRepository roadmapNodeRepository;
    private final RoadmapRepository roadmapRepository;

    @Transactional
    public RoadmapNode create(RoadmapNode node) {
        Roadmap roadmap = lockRoadmap(node.getRoadmap().getId());
        validateTree(node);
        RoadmapNode saved = roadmapNodeRepository.save(node);
        requireReview(roadmap);
        return saved;
    }

    public RoadmapNode getById(Long id) {
        return roadmapNodeRepository.findById(id).orElseThrow(() -> new RuntimeException("Roadmap node not found"));
    }

    public List<RoadmapNode> getAll() {
        return roadmapNodeRepository.findAll();
    }

    @Transactional
    public void delete(Long id) {
        RoadmapNode node = getById(id);
        Roadmap roadmap = lockRoadmap(node.getRoadmap().getId());
        roadmapNodeRepository.deleteById(id);
        requireReview(roadmap);
    }

    public List<RoadmapNode> findByRoadmapId(Long roadmapId) {
        List<RoadmapNode> nodes = roadmapNodeRepository.findByRoadmap_IdOrderByOrderIndexAscIdAsc(roadmapId,
                org.springframework.data.domain.PageRequest.of(0, 1001));
        if (nodes.size() > 1000) throw new IllegalArgumentException("Roadmap exceeds the 1000-step limit");
        long characters = 0;
        for (RoadmapNode node : nodes) {
            characters += node.getContent() == null ? 0 : node.getContent().length();
            if (characters > 2000000) throw new IllegalArgumentException("Roadmap exceeds the 2-million-character limit");
            java.util.Set<Long> ids = new java.util.HashSet<>();
            int depth = 0;
            for (RoadmapNode current = node; current != null; current = current.getParentStep()) {
                if (++depth > 32 || current.getId() != null && !ids.add(current.getId())) {
                    throw new IllegalArgumentException("Roadmap steps must be acyclic and at most 32 levels deep");
                }
            }
        }
        return nodes;
    }

    public List<RoadmapNode> findByParentId(Long parentId) {
        return roadmapNodeRepository.findByParentStep_IdOrderByOrderIndexAscIdAsc(parentId);
    }

    private Roadmap lockRoadmap(Long id) {
        return roadmapRepository.lockById(id)
                .orElseThrow(() -> new EntityNotFoundException("Roadmap entity not found"));
    }

    private void requireReview(Roadmap roadmap) {
        roadmap.setModerationStatus(ModerationStatus.PENDING);
        roadmap.setModerationNote(null);
        roadmapRepository.save(roadmap);
    }

    private void validateTree(RoadmapNode candidate) {
        List<RoadmapNode> nodes = roadmapNodeRepository
                .findByRoadmap_IdOrderByOrderIndexAscIdAsc(candidate.getRoadmap().getId(),
                        org.springframework.data.domain.PageRequest.of(0, 1001));
        if (nodes.size() > 1000 || (candidate.getId() == null && nodes.size() >= 1000)) {
            throw new IllegalArgumentException("A roadmap can contain at most 1000 steps");
        }
        java.util.Map<Long, RoadmapNode> byId = new java.util.HashMap<>();
        for (RoadmapNode node : nodes) byId.put(node.getId(), node);
        if (candidate.getId() != null) byId.put(candidate.getId(), candidate);
        java.util.ArrayList<RoadmapNode> checked = new java.util.ArrayList<>(byId.values());
        if (candidate.getId() == null) checked.add(candidate);
        if (checked.stream().mapToLong(n -> n.getContent() == null ? 0 : n.getContent().length()).sum() > 2000000) {
            throw new IllegalArgumentException("Roadmap exceeds the 2-million-character limit");
        }
        for (RoadmapNode node : checked) {
            java.util.Set<RoadmapNode> visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            java.util.Set<Long> ids = new java.util.HashSet<>();
            int depth = 0;
            for (RoadmapNode current = node; current != null; ) {
                if (++depth > 32 || !visited.add(current)
                        || (current.getId() != null && !ids.add(current.getId()))) {
                    throw new IllegalArgumentException("Roadmap steps must be acyclic and at most 32 levels deep");
                }
                if (current.getRoadmap() == null || !candidate.getRoadmap().getId().equals(current.getRoadmap().getId())) {
                    throw new IllegalArgumentException("Parent step must belong to this roadmap");
                }
                RoadmapNode parent = current.getParentStep();
                current = parent == null ? null : byId.getOrDefault(parent.getId(), parent);
            }
        }
    }
}
