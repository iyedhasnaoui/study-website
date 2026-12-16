package com.studywebsite.service;

import com.studywebsite.security.AuthorVisibility;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Roadmap;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.service.roadmap.RoadmapAccessDeniedException;
import com.studywebsite.service.roadmap.RoadmapGraphService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RoadmapService {

    private final RoadmapRepository roadmapRepository;
    private final RoadmapGraphService roadmapGraphService;
    private final com.studywebsite.service.vote.VoteService voteService;

    @PersistenceContext
    private EntityManager entityManager;

    /**
     * Sends an edited roadmap back to moderation and bumps its version even when only nodes or edges
     * changed, so an administrator cannot approve content that changed after they reviewed it.
     * Must run inside the caller's transaction.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void markChangedForReview(Roadmap roadmap) {
        roadmap.setModerationStatus(ModerationStatus.PENDING);
        roadmap.setModerationNote(null);
        roadmap.setPublishedUpdatedAt(null);
        Roadmap managed = entityManager.contains(roadmap) ? roadmap : entityManager.merge(roadmap);
        entityManager.lock(managed, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
    }

    @Transactional
    public Roadmap create(Roadmap roadmap) {
        Roadmap saved = roadmapRepository.save(roadmap);
        roadmapGraphService.createRootNode(saved);
        return saved;
    }

    public Roadmap save(Roadmap roadmap) {
        return roadmapRepository.save(roadmap);
    }

    public Roadmap getById(Long id) {
        return roadmapRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Roadmap entity not found"));
    }

    @Transactional(readOnly = true)
    public Roadmap getByIdWithTags(Long id) {
        return roadmapRepository.findByIdWithTags(id)
                .orElseThrow(() -> new EntityNotFoundException("Roadmap entity not found"));
    }

    @Transactional(readOnly = true)
    public List<Roadmap> getVisibleRoadmaps(Long viewerId, boolean isAdmin) {
        return roadmapRepository.findVisibleRoadmaps(viewerId, isAdmin).stream()
                .filter(roadmap -> isAdmin || AuthorVisibility.isVisible(roadmap.getAuthor(), null))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Roadmap> getApprovedRoadmaps() {
        return roadmapRepository.findByModerationStatusOrderByTitleAsc(com.studywebsite.model.ModerationStatus.APPROVED).stream()
                .filter(roadmap -> AuthorVisibility.isVisible(roadmap.getAuthor()))
                .toList();
    }

    public List<Roadmap> getAll() {
        return roadmapRepository.findAll();
    }

    @Transactional
    public void delete(Long id) {
        if (!roadmapRepository.existsById(id)) {
            throw new EntityNotFoundException("Roadmap entity not found");
        }
        roadmapGraphService.deleteGraph(id);
        roadmapGraphService.clearLinksTo(id);
        voteService.forget(com.studywebsite.model.VoteTarget.ROADMAP, List.of(id));
        roadmapRepository.deleteById(id);
    }

    public List<Roadmap> findByAuthorId(Long authorId) {
        return roadmapRepository.findByAuthor_Id(authorId);
    }

    public List<Roadmap> searchByTitle(String titlePart) {
        return roadmapRepository.findByTitleContainingIgnoreCase(titlePart);
    }

    public void assertCanEdit(Roadmap roadmap, AuthenticatedUserPrincipal principal) {
        if (principal.isAdmin()) {
            return;
        }
        if (roadmap.getModerationStatus() == ModerationStatus.REJECTED) {
            throw new RoadmapAccessDeniedException("Rejected roadmaps cannot be edited");
        }
        if (!principal.canContribute()) {
            throw new RoadmapAccessDeniedException("Your role does not allow changing roadmaps");
        }
        Long authorId = roadmap.getAuthor() != null ? roadmap.getAuthor().getId() : null;
        if (authorId == null || !authorId.equals(principal.userId())) {
            throw new RoadmapAccessDeniedException("Only the author can change this roadmap");
        }
    }
}
