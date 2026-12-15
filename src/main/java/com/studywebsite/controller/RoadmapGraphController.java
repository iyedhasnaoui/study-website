package com.studywebsite.controller;

import com.studywebsite.dto.RoadmapGraphResponseDto;
import com.studywebsite.dto.RoadmapGraphSaveDto;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.RoadmapEdge;
import com.studywebsite.model.RoadmapNode;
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
        return dto;
    }
}
