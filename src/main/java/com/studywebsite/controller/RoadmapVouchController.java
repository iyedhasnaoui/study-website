package com.studywebsite.controller;

import com.studywebsite.dto.RoadmapNodeVouchDto;
import com.studywebsite.dto.RoadmapVouchRequest;
import com.studywebsite.model.Roadmap;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.security.CurrentUser;
import com.studywebsite.service.RoadmapService;
import com.studywebsite.service.roadmap.RoadmapVouchService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** "Vouched by" on roadmap steps. Every new vouch waits in the admin queue (area VOUCH). */
@RestController
@RequestMapping("/api/roadmaps/{roadmapId}")
@RequiredArgsConstructor
public class RoadmapVouchController {

    private final RoadmapService roadmapService;
    private final RoadmapVouchService vouchService;

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @PostMapping("/nodes/{nodeId}/vouches")
    public ResponseEntity<RoadmapNodeVouchDto> add(@PathVariable Long roadmapId, @PathVariable Long nodeId,
                                                   @Valid @RequestBody RoadmapVouchRequest request) {
        AuthenticatedUserPrincipal principal = CurrentUser.require();
        Roadmap roadmap = visibleRoadmap(roadmapId, principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(vouchService.add(roadmap, nodeId, request, principal));
    }

    @DeleteMapping("/vouches/{vouchId}")
    public ResponseEntity<Void> remove(@PathVariable Long roadmapId, @PathVariable Long vouchId) {
        AuthenticatedUserPrincipal principal = CurrentUser.require();
        vouchService.remove(visibleRoadmap(roadmapId, principal), vouchId, principal);
        return ResponseEntity.noContent().build();
    }

    /**
     * Published forum posts, learning materials and roadmaps of a member (empty: the caller), to link one
     * of them to a vouch.
     */
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @GetMapping("/vouch-submissions")
    public ResponseEntity<List<RoadmapVouchService.SubmissionOption>> submissions(
            @PathVariable Long roadmapId,
            @RequestParam(name = "username", required = false) String username) {
        AuthenticatedUserPrincipal principal = CurrentUser.require();
        return ResponseEntity.ok(vouchService.submissionsOf(visibleRoadmap(roadmapId, principal), username, principal));
    }

    private Roadmap visibleRoadmap(Long roadmapId, AuthenticatedUserPrincipal principal) {
        Roadmap roadmap = roadmapService.getByIdWithTags(roadmapId);
        if (!RoadmapController.isVisibleTo(roadmap, principal)) {
            throw new EntityNotFoundException("Roadmap not found");
        }
        return roadmap;
    }
}
