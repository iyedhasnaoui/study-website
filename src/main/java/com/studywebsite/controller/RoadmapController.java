package com.studywebsite.controller;

import com.studywebsite.security.AuthorVisibility;
import com.studywebsite.dto.RoadmapCreateDto;
import com.studywebsite.dto.RoadmapResponseDto;
import com.studywebsite.dto.RoadmapUpdateDto;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.User;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.security.CurrentUser;
import com.studywebsite.service.RoadmapService;
import com.studywebsite.service.TagService;
import com.studywebsite.service.roadmap.RoadmapGraphService;
import com.studywebsite.service.roadmap.RoadmapRevisionService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/roadmaps")
@RequiredArgsConstructor
public class RoadmapController {

    private final RoadmapService roadmapService;
    private final RoadmapGraphService roadmapGraphService;
    private final RoadmapRevisionService revisions;
    private final RoadmapMapper mapper;
    private final UserRepository userRepository;
    private final com.studywebsite.service.vote.VoteService voteService;

    @Autowired(required = false)
    private TagService tagService;

    @GetMapping
    public ResponseEntity<Object> getAll(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long authorId,
            @RequestParam(required = false) List<Long> tagIds,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        AuthenticatedUserPrincipal principal = CurrentUser.find().orElse(null);
        Long viewerId = principal != null ? principal.userId() : null;
        boolean isAdmin = principal != null && principal.isAdmin();


        // Fetch only visible roadmaps from DB instead of loading all into memory
        List<Roadmap> roadmaps = roadmapService.getVisibleRoadmaps(viewerId, isAdmin);

        if (authorId != null) {
            roadmaps = roadmaps.stream()
                    .filter(r -> r.getAuthor() != null && authorId.equals(r.getAuthor().getId()))
                    .collect(Collectors.toList());
        }

        if (q != null && !q.isBlank()) {
            String query = q.trim().toLowerCase();
            roadmaps = roadmaps.stream()
                    .filter(r ->
                            (r.getTitle() != null && r.getTitle().toLowerCase().contains(query)) ||
                                    (r.getDescription() != null && r.getDescription().toLowerCase().contains(query)))
                    .collect(Collectors.toList());
        }

        if (tagIds != null && !tagIds.isEmpty()) {
            java.util.Set<Long> requested = java.util.Set.copyOf(tagIds);
            roadmaps = roadmaps.stream()
                    .filter(r -> r.getTags() != null && r.getTags().stream()
                            .map(t -> t.getId()).collect(java.util.stream.Collectors.toSet()).containsAll(requested))
                    .collect(Collectors.toList());
        }

        if (tag != null && !tag.isBlank()) {
            String tagName = tag.trim().toLowerCase();
            roadmaps = roadmaps.stream()
                    .filter(r -> r.getTags() != null && r.getTags().stream()
                            .anyMatch(t -> t.getName() != null && t.getName().toLowerCase().equals(tagName)))
                    .collect(Collectors.toList());
        }

        java.util.Map<Long, com.studywebsite.service.vote.VoteService.Tally> votes = voteService.tallies(
                com.studywebsite.model.VoteTarget.ROADMAP,
                roadmaps.stream().filter(r -> com.studywebsite.service.vote.VoteService.published(r.getModerationStatus()))
                        .map(Roadmap::getId).toList(),
                principal);
        List<RoadmapResponseDto> dtos = roadmaps.stream().map(roadmap -> toDto(roadmap, principal, votes)).toList();
        if (page != null && size != null) {
            return ResponseEntity.ok(paginate(dtos, page, size));
        }
        return ResponseEntity.ok(dtos);
    }

    /** Approved roadmaps only (id + title), used for autocomplete suggestions. */
    @GetMapping("/approved-titles")
    public List<java.util.Map<String, Object>> approvedTitles() {
        return roadmapService.getApprovedRoadmaps().stream()
                .map(r -> java.util.Map.<String, Object>of("id", r.getId(), "title", r.getTitle()))
                .toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<RoadmapResponseDto> getById(@PathVariable Long id) {
        Roadmap roadmap = roadmapService.getByIdWithTags(id);
        AuthenticatedUserPrincipal principal = CurrentUser.find().orElse(null);

        if (!isVisibleTo(roadmap, principal)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(toDto(roadmap, principal));
    }

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping
    public ResponseEntity<RoadmapResponseDto> create(@Valid @RequestBody RoadmapCreateDto dto) {
        AuthenticatedUserPrincipal principal = CurrentUser.require();

        Roadmap roadmap = new Roadmap();
        roadmap.setTitle(dto.getTitle());
        roadmap.setDescription(dto.getDescription());

        User author = userRepository.findById(principal.userId())
                .orElseThrow(() -> new EntityNotFoundException("User not found"));
        roadmap.setAuthor(author);
        roadmap.setModerationStatus(ModerationStatus.PENDING);

        if (tagService != null) {
            TagService.AppliedTags selected =
                    tagService.resolveSelection(dto.getTagSelection(), List.of(), principal.userId());
            roadmap.setTags(selected.tags());
            roadmap.setInstitutionOrder(new java.util.ArrayList<>(selected.institutionOrder()));
        }

        Roadmap saved = roadmapService.create(roadmap);
        return ResponseEntity.created(URI.create("/api/roadmaps/" + saved.getId()))
                .body(toDto(roadmapService.getByIdWithTags(saved.getId()), principal));
    }

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PutMapping("/{id}")
    public ResponseEntity<RoadmapResponseDto> update(
            @PathVariable Long id,
            @Valid @RequestBody RoadmapUpdateDto dto) {

        AuthenticatedUserPrincipal principal = CurrentUser.require();
        Roadmap existing = roadmapService.getByIdWithTags(id);
        roadmapService.assertCanEdit(existing, principal);

        TagService.AppliedTags selected = dto.getTagSelection() != null && tagService != null
                ? tagService.resolveSelection(dto.getTagSelection(), List.of(), principal.userId())
                : null;
        java.util.Set<com.studywebsite.model.ZitounaTag> tags = selected == null ? null : selected.tags();

        if (revisions.editsGoToRevision(existing)) {
            // The approved roadmap stays public; the edit waits in its pending revision.
            revisions.open(existing);
            if (dto.getTitle() != null) existing.setPendingTitle(dto.getTitle());
            if (dto.getDescription() != null) existing.setPendingDescription(dto.getDescription());
            if (tags != null) {
                existing.getPendingTags().clear();
                existing.getPendingTags().addAll(tags);
                existing.getPendingInstitutionOrder().clear();
                existing.getPendingInstitutionOrder().addAll(selected.institutionOrder());
            }
        } else {
            if (dto.getTitle() != null) existing.setTitle(dto.getTitle());
            if (dto.getDescription() != null) existing.setDescription(dto.getDescription());
            if (tags != null) {
                existing.setTags(tags);
                existing.getInstitutionOrder().clear();
                existing.getInstitutionOrder().addAll(selected.institutionOrder());
            }
            // An edit to unpublished content goes back through moderation.
            existing.setPublishedUpdatedAt(null);
            existing.setModerationStatus(ModerationStatus.PENDING);
            existing.setModerationNote(null);
        }

        roadmapService.save(existing);
        return ResponseEntity.ok(toDto(roadmapService.getByIdWithTags(id), principal));
    }

    // Deleting whole roadmaps is reserved for ADMIN; contributors may not delete content.
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        AuthenticatedUserPrincipal principal = CurrentUser.require();
        roadmapService.assertCanEdit(roadmapService.getById(id), principal);

        roadmapService.delete(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Readers see approved and legacy roadmaps; authors and administrators can also see
     * roadmaps awaiting moderation or rejected by a moderator.
     */
    static boolean isVisibleTo(Roadmap roadmap, AuthenticatedUserPrincipal principal) {
        if (!AuthorVisibility.isVisible(roadmap.getAuthor(), principal)) return false;
        if ((principal != null && principal.isAdmin())
                || roadmap.getModerationStatus() == null
                || roadmap.getModerationStatus() == ModerationStatus.APPROVED) {
            return true;
        }
        return principal != null
                && roadmap.getAuthor() != null
                && principal.userId().equals(roadmap.getAuthor().getId());
    }

    /** The author and administrators see a pending revision; everyone else the approved roadmap. */
    private RoadmapResponseDto toDto(Roadmap roadmap, AuthenticatedUserPrincipal principal) {
        java.util.Map<Long, com.studywebsite.service.vote.VoteService.Tally> votes =
                com.studywebsite.service.vote.VoteService.published(roadmap.getModerationStatus())
                        ? voteService.tallies(com.studywebsite.model.VoteTarget.ROADMAP, List.of(roadmap.getId()), principal)
                        : java.util.Map.of();
        return toDto(roadmap, principal, votes);
    }

    private RoadmapResponseDto toDto(Roadmap roadmap, AuthenticatedUserPrincipal principal,
                                     java.util.Map<Long, com.studywebsite.service.vote.VoteService.Tally> votes) {
        RoadmapResponseDto dto;
        if (revisions.showsRevision(roadmap, principal)) {
            RoadmapRevisionService.Graph graph = revisions.graph(roadmap);
            dto = mapper.toRoadmapDto(revisions.view(roadmap), graph.nodes(), graph.edges());
            dto.setPendingRevision(true);
        } else {
            dto = mapper.toRoadmapDto(
                    roadmap,
                    roadmapGraphService.findNodes(roadmap.getId()),
                    roadmapGraphService.findEdges(roadmap.getId()));
        }
        if (isAuthor(roadmap, principal)) {
            dto.setEditRejectedAt(roadmap.getEditRejectedAt());
            dto.setEditRejectionNote(roadmap.getEditRejectionNote());
            dto.setApprovalNote(roadmap.getApprovalNote());
        }
        // Only a published roadmap has votes; null tells the client there is nothing to upvote.
        com.studywebsite.service.vote.VoteService.Tally tally = votes.get(roadmap.getId());
        dto.setUpvotes(tally == null ? null : tally.upvotes());
        dto.setUpvoted(tally != null && tally.upvoted());
        return dto;
    }

    static boolean isAuthor(Roadmap roadmap, AuthenticatedUserPrincipal principal) {
        return principal != null && roadmap.getAuthor() != null
                && principal.userId().equals(roadmap.getAuthor().getId());
    }

    private <T> com.studywebsite.dto.zitouna.ZitounaDtos.PaginatedResponse<T> paginate(List<T> all, int page, int size) {
        int p = Math.max(0, page);
        int s = Math.max(1, Math.min(size, 100));
        int from = p * s;
        int to = Math.min(from + s, all.size());
        List<T> content = from >= all.size() ? List.of() : all.subList(from, to);
        return new com.studywebsite.dto.zitouna.ZitounaDtos.PaginatedResponse<>(content, p, s, (long) all.size());
    }
}
