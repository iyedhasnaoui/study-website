package com.studywebsite.service;

import com.studywebsite.model.Roadmap;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.repository.RoadmapRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RoadmapService {
    private final RoadmapRepository roadmapRepository;

    public Roadmap create(Roadmap roadmap) {
        return roadmapRepository.save(roadmap);
    }

    public Roadmap getById(Long id) {
        return roadmapRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Roadmap entity not found"));
    }

    public Roadmap getPublishedById(Long id) {
        Roadmap roadmap = getById(id);
        // Match the public roadmap-detail policy, including legacy null statuses.
        if (roadmap.getModerationStatus() != null
                && roadmap.getModerationStatus() != ModerationStatus.APPROVED) {
            throw new EntityNotFoundException("Roadmap entity not found");
        }
        return roadmap;
    }

    public List<Roadmap> getAll() {
        return roadmapRepository.findAll();
    }

    public List<Roadmap> getPublicPage(String query, Long authorId, int page, int size) {
        PublicContentQuery.page(page, size);
        return roadmapRepository.findAll(PublicContentQuery.published(query, null, "title", "description", authorId, false),
                PublicContentQuery.page(page, Math.min(size, 5))).getContent();
    }

    public void delete(Long id) {
        if (!roadmapRepository.existsById(id)) {
            throw new EntityNotFoundException("Roadmap entity not found");
        }
        roadmapRepository.deleteById(id);
    }

    public List<Roadmap> findByAuthorId(Long authorId) {
        return roadmapRepository.findByAuthor_Id(authorId);
    }

    public List<Roadmap> searchByTitle(String titlePart) {
        return roadmapRepository.findByTitleContainingIgnoreCase(titlePart);
    }
}
