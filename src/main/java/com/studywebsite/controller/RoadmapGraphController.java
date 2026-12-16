package com.studywebsite.controller;

import com.studywebsite.dto.RoadmapGraphResponseDto;
import com.studywebsite.dto.RoadmapGraphSaveDto;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.RoadmapEdge;
import com.studywebsite.model.RoadmapLinkTarget;
import com.studywebsite.model.RoadmapNode;
import com.studywebsite.model.ZitounaTag;
import com.studywebsite.dto.zitouna.ZitounaDtos;
import com.studywebsite.service.ZitounaService;
import com.studywebsite.service.roadmap.RoadmapLinkService;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.security.CurrentUser;
import com.studywebsite.service.RoadmapService;
import com.studywebsite.service.roadmap.RoadmapGraphService;
import com.studywebsite.service.roadmap.RoadmapGraphValidator;
import com.studywebsite.service.roadmap.RoadmapRevisionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/roadmaps/{roadmapId}")
@RequiredArgsConstructor
public class RoadmapGraphController {

    private final RoadmapService roadmapService;
    private final UserRepository userRepository;
    private final RoadmapGraphService roadmapGraphService;
    private final RoadmapGraphValidator validator;
    private final RoadmapRevisionService revisions;
    private final RoadmapMapper mapper;
    private final RoadmapLinkService linkService;
    private final ZitounaService zitounaService;
    private final com.studywebsite.service.vote.VoteService voteService;

    @GetMapping("/graph")
    public ResponseEntity<RoadmapGraphResponseDto> getGraph(@PathVariable Long roadmapId) {
        Roadmap roadmap = roadmapService.getByIdWithTags(roadmapId);
        AuthenticatedUserPrincipal principal = CurrentUser.find().orElse(null);

        if (!RoadmapController.isVisibleTo(roadmap, principal)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(readGraph(roadmap, principal));
    }

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PutMapping("/graph")
    public ResponseEntity<RoadmapGraphResponseDto> saveGraph(
            @PathVariable Long roadmapId,
            @Valid @RequestBody RoadmapGraphSaveDto payload) {

        Roadmap roadmap = requireEditableRoadmap(roadmapId);
        // New inside links must point at published content; links a step already had are kept as they are.
        linkService.checkNewTargets(roadmap.getId(), payload, revisions.currentLinks(roadmap), CurrentUser.require());
        if (revisions.editsGoToRevision(roadmap)) {
            // The approved graph stays public; the edit waits in the pending revision.
            revisions.open(roadmap);
            revisions.saveGraph(roadmap, payload);
        } else {
            roadmapService.markChangedForReview(roadmap);
            roadmapGraphService.saveGraph(roadmap, payload);
        }
        return ResponseEntity.ok(readGraph(roadmap, CurrentUser.require()));
    }

    /** Splits a step and the branch below it into a roadmap of its own. */
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping("/nodes/{nodeId}/extract")
    public ResponseEntity<RoadmapGraphResponseDto> extractNode(
            @PathVariable Long roadmapId,
            @PathVariable Long nodeId) {

        AuthenticatedUserPrincipal principal = CurrentUser.require();
        Roadmap roadmap = roadmapService.getById(roadmapId);
        roadmapService.assertCanEdit(roadmap, principal);

        Roadmap extracted;
        if (revisions.editsGoToRevision(roadmap)) {
            // The new roadmap is queued as usual; the approved original stays public until its revision is approved.
            revisions.open(roadmap);
            extracted = revisions.extract(roadmap, nodeId, userRepository.getReferenceById(principal.userId()));
        } else {
            extracted = roadmapGraphService.extractNode(
                    roadmap, nodeId, userRepository.getReferenceById(principal.userId()));
            roadmapService.markChangedForReview(roadmap);
        }
        return ResponseEntity.created(URI.create("/api/roadmaps/" + extracted.getId() + "/graph"))
                .body(readGraph(roadmapService.getByIdWithTags(extracted.getId()), principal));
    }

    /**
     * Published content an editor can link a step to. By default only items sharing at least one tag with the
     * roadmap (its pending tags while an edit is open); {@code allTags=true} searches everything.
     */
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @GetMapping("/link-candidates")
    public ResponseEntity<List<LinkCandidate>> linkCandidates(
            @PathVariable Long roadmapId,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "type", required = false) RoadmapLinkTarget type,
            @RequestParam(name = "allTags", defaultValue = "false") boolean allTags) {

        Roadmap roadmap = requireEditableRoadmap(roadmapId);
        Set<Long> roadmapTags = (roadmap.getRevisionStatus() != null ? roadmap.getPendingTags() : roadmap.getTags())
                .stream().map(ZitounaTag::getId).collect(Collectors.toSet());
        Set<String> areas = type == null ? Set.of() : Set.of(feedArea(type));

        List<LinkCandidate> candidates = zitounaService.feed(query, areas, Set.of()).stream()
                .filter(item -> !("ROADMAP".equals(item.area()) && roadmap.getId().equals(item.id())))
                .filter(item -> allTags || item.tags().stream().anyMatch(tag -> roadmapTags.contains(tag.id())))
                .limit(MAX_CANDIDATES)
                .map(item -> new LinkCandidate(linkTarget(item.area()), item.id(), item.title(),
                        item.tags().stream().map(ZitounaDtos.TagResponse::name).toList()))
                .toList();
        return ResponseEntity.ok(candidates);
    }

    public record LinkCandidate(RoadmapLinkTarget targetType, Long targetId, String title, List<String> tags) {
    }

    private static final int MAX_CANDIDATES = 20;

    private static String feedArea(RoadmapLinkTarget type) {
        return switch (type) {
            case FORUM -> "FORUM";
            case MATERIAL -> "LEARNING_MATERIAL";
            case FAQ -> "FAQ";
            case ROADMAP -> "ROADMAP";
        };
    }

    private static RoadmapLinkTarget linkTarget(String area) {
        return switch (area) {
            case "FORUM" -> RoadmapLinkTarget.FORUM;
            case "LEARNING_MATERIAL" -> RoadmapLinkTarget.MATERIAL;
            case "FAQ" -> RoadmapLinkTarget.FAQ;
            default -> RoadmapLinkTarget.ROADMAP;
        };
    }

    private Roadmap requireEditableRoadmap(Long roadmapId) {
        AuthenticatedUserPrincipal principal = CurrentUser.require();
        Roadmap roadmap = roadmapService.getByIdWithTags(roadmapId);
        roadmapService.assertCanEdit(roadmap, principal);
        return roadmap;
    }

    /** The author and administrators see a pending revision; everyone else the approved graph. */
    private RoadmapGraphResponseDto readGraph(Roadmap roadmap, AuthenticatedUserPrincipal principal) {
        RoadmapGraphResponseDto dto;
        if (revisions.showsRevision(roadmap, principal)) {
            RoadmapRevisionService.Graph graph = revisions.graph(roadmap);
            dto = mapper.toGraphDto(revisions.view(roadmap), graph.nodes(), graph.edges(),
                    validator.advisories(graph.nodes().size()));
            dto.setPendingRevision(true);
        } else {
            List<RoadmapNode> nodes = roadmapGraphService.findNodes(roadmap.getId());
            List<RoadmapEdge> edges = roadmapGraphService.findEdges(roadmap.getId());
            dto = mapper.toGraphDto(roadmap, nodes, edges, validator.advisories(nodes.size()));
        }
        if (RoadmapController.isAuthor(roadmap, principal)) {
            dto.setEditRejectedAt(roadmap.getEditRejectedAt());
            dto.setEditRejectionNote(roadmap.getEditRejectionNote());
            dto.setApprovalNote(roadmap.getApprovalNote());
        }
        // Only a published roadmap has votes; null tells the client there is nothing to upvote.
        if (com.studywebsite.service.vote.VoteService.published(roadmap.getModerationStatus())) {
            com.studywebsite.service.vote.VoteService.Tally tally =
                    voteService.tally(com.studywebsite.model.VoteTarget.ROADMAP, roadmap.getId(), principal);
            if (tally != null) {
                dto.setUpvotes(tally.upvotes());
                dto.setUpvoted(tally.upvoted());
            }
        }
        return dto;
    }
}
