package com.studywebsite.controller;

import com.studywebsite.dto.zitouna.ZitounaDtos;
import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;
import com.studywebsite.service.AdminGuard;
import com.studywebsite.service.TagService;
import com.studywebsite.service.ZitounaService;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class TagController {
    private final TagService tagService;
    private final AdminGuard adminGuard;
    private final ZitounaService zitounaService;

    @GetMapping("/api/tag-types")
    public List<ZitounaDtos.TagTypeResponse> listTypes() {
        return tagService.listTypes();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/admin/tag-types")
    public ResponseEntity<ZitounaDtos.TagTypeResponse> createType(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ZitounaDtos.TagTypeRequest request
    ) {
//        adminGuard.requireAdmin(principal.userId());
        ///TODO:  ^FOR SECURITY REASONS WE MIGHT WANT TO BRING THIS BACK !!!
        ZitounaDtos.TagTypeResponse created = tagService.createType(request);
        return ResponseEntity.created(URI.create("/api/tag-types/" + created.id())).body(created);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/api/admin/tag-types/{id}")
    public ZitounaDtos.TagTypeResponse updateType(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ZitounaDtos.TagTypeRequest request
    ) {
//        adminGuard.requireAdmin(principal.userId());
        ///TODO:  ^FOR SECURITY REASONS WE MIGHT WANT TO BRING THIS BACK !!!
        ZitounaDtos.TagTypeResponse updated = tagService.updateType(id, request);
        zitounaService.markContentThatBreaksCurrentTagRules();
        return updated;
    }

    @GetMapping("/api/tags")
    public List<ZitounaDtos.TagResponse> listTags(
            @RequestParam(required = false) TagStatus status,
            @RequestParam(required = false) TagField field,
            @RequestParam(required = false) String q,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        // Public endpoint: only administrators may list every proposal/rejection and their reasons.
        if (principal != null && principal.isAdmin()) {
            return tagService.listTags(status, field, q);
        }
        return tagService.listPublicTags(status, field, q, principal == null ? null : principal.userId());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/admin/tags")
    public ResponseEntity<ZitounaDtos.TagResponse> createTag(
            @Valid @RequestBody ZitounaDtos.TagCreateRequest request
    ) {
        ZitounaDtos.TagResponse created = tagService.createApprovedTag(request);
        return ResponseEntity.created(URI.create("/api/tags/" + created.id())).body(created);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/api/admin/tags/{id}")
    public ZitounaDtos.TagUpdateResponse updateTag(
            @PathVariable Long id,
            @Valid @RequestBody ZitounaDtos.TagUpdateRequest request
    ) {
        return zitounaService.updateTag(id, request);
    }

    /** Checks an edit without saving it and counts the published contributions it would send to "needs fixing". */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/api/admin/tags/{id}/edit-impact")
    public ZitounaDtos.TagEditImpactResponse tagEditImpact(
            @PathVariable Long id,
            @RequestParam String name,
            @RequestParam Long typeId
    ) {
        return zitounaService.tagEditImpact(id, name, typeId);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/api/admin/tags/proposals")
    public List<ZitounaDtos.TagResponse> proposals(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
//        adminGuard.requireAdmin(principal.userId()); // this one checks database instead of the security context
        ///TODO:  ^FOR SECURITY REASONS WE MIGHT WANT TO BRING THIS BACK !!!
        return tagService.listTags(TagStatus.PROPOSED, null, null);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/admin/tags/{id}/approve")
    public ZitounaDtos.TagResponse approve(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ZitounaDtos.TagDecisionRequest request
    ) {
//        adminGuard.requireAdmin(principal.userId());
        ///TODO:  ^FOR SECURITY REASONS WE MIGHT WANT TO BRING THIS BACK !!!
        return tagService.approve(id, request);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/admin/tags/merge")
    public ZitounaDtos.TagResponse merge(@Valid @RequestBody ZitounaDtos.TagMergeRequest request) {
        return zitounaService.mergeTags(request);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/admin/tags/{id}/reject")
    public ZitounaDtos.TagResponse reject(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) ZitounaDtos.ModerationDecisionRequest request
    ) {
//        adminGuard.requireAdmin(principal.userId());
        ///TODO:  ^FOR SECURITY REASONS WE MIGHT WANT TO BRING THIS BACK !!!
        return zitounaService.rejectTag(id, request);
    }
}
