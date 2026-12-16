package com.studywebsite.controller;

import com.studywebsite.dto.ForumPostCreateDto;
import com.studywebsite.dto.RoadmapCreateDto;
import com.studywebsite.dto.zitouna.ZitounaDtos;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.service.AdminGuard;
import com.studywebsite.service.ZitounaService;
import com.studywebsite.service.ForumReplyService;
import com.studywebsite.service.media.ForumAttachmentService;
import com.studywebsite.service.vote.VoteService;
import com.studywebsite.model.VoteTarget;
import com.studywebsite.dto.FileAccessResponse;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;

import java.net.URI;
import java.util.List;
import java.util.Set;

@RestController
@RequiredArgsConstructor
public class ZitounaController {
    private final ZitounaService zitounaService;
    private final AdminGuard adminGuard;
    private final ForumReplyService forumReplyService;
    private final ForumAttachmentService forumAttachmentService;
    private final VoteService voteService;

    @GetMapping("/api/zitouna/feed")
    public Object feed(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Set<String> areas,
            @RequestParam(required = false) Set<Long> tagIds,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        List<ZitounaDtos.FeedItemResponse> all = zitounaService.feed(q, areas, tagIds);
        if (page != null && size != null) {
            return paginate(all, page, size);
        }
        return all;
    }

    @GetMapping("/api/learning-materials")
    public Object materials(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam(defaultValue = "false") boolean includeMine,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Set<Long> tagIds,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        List<ZitounaDtos.LearningMaterialResponse> all = withVotes(zitounaService.listMaterials(includeMine && principal != null,
                principal == null ? null : principal.userId(), q, tagIds), principal);
        if (page != null && size != null) {
            return paginate(all, page, size);
        }
        return all;
    }

    @GetMapping("/api/learning-materials/{id}")
    public ZitounaDtos.LearningMaterialResponse material(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id
    ) {
        return withVotes(zitounaService.getMaterial(id, principal), principal);
    }

    /** Adds the upvotes of the published materials, in one lookup. */
    private List<ZitounaDtos.LearningMaterialResponse> withVotes(List<ZitounaDtos.LearningMaterialResponse> materials,
                                                                AuthenticatedUserPrincipal principal) {
        List<Long> ids = materials.stream().filter(ZitounaDtos.LearningMaterialResponse::published)
                .map(ZitounaDtos.LearningMaterialResponse::id).toList();
        if (ids.isEmpty()) return materials;
        java.util.Map<Long, VoteService.Tally> votes = voteService.tallies(VoteTarget.MATERIAL, ids, principal);
        return materials.stream().map(material -> {
            VoteService.Tally tally = votes.get(material.id());
            return tally == null ? material : material.withVotes(tally.upvotes(), tally.upvoted());
        }).toList();
    }

    private ZitounaDtos.LearningMaterialResponse withVotes(ZitounaDtos.LearningMaterialResponse material,
                                                           AuthenticatedUserPrincipal principal) {
        return withVotes(List.of(material), principal).get(0);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/api/admin/learning-materials/{id}")
    public ResponseEntity<Void> deleteLearningMaterial(@PathVariable Long id) {
        zitounaService.deleteLearningMaterial(id);
        return ResponseEntity.noContent().build();
    }

    /** The author deletes: at once when never approved (204), otherwise a request for an administrator (202). */
    @DeleteMapping("/api/learning-materials/{id}")
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    public ResponseEntity<Void> deleteOwnMaterial(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id
    ) {
        return zitounaService.deleteOwnMaterial(id, principal)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.accepted().build();
    }

    @DeleteMapping("/api/learning-materials/{id}/deletion-request")
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    public ResponseEntity<Void> withdrawMaterialDeletion(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id
    ) {
        zitounaService.withdrawMaterialDeletion(id, principal);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/api/learning-materials", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    public ResponseEntity<ZitounaDtos.LearningMaterialResponse> submitMaterial(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestPart("payload") ZitounaDtos.LearningMaterialRequest request,
            @RequestPart("file") MultipartFile file
    ) {
        ZitounaDtos.LearningMaterialResponse created = zitounaService.submitMaterial(request, file, principal.userId());
        return ResponseEntity.created(URI.create("/api/learning-materials/" + created.id())).body(created);
    }

    /** The owner edits the details and tags; an approved material stays public until the edit is approved. */
    @PutMapping(value = "/api/learning-materials/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    public ZitounaDtos.LearningMaterialResponse editMaterial(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ZitounaDtos.LearningMaterialRequest request
    ) {
        return withVotes(zitounaService.editMaterial(id, request, principal), principal);
    }

    /** The same edit with a replacement file (optional): it waits for approval beside the published file. */
    @PutMapping(value = "/api/learning-materials/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    public ZitounaDtos.LearningMaterialResponse editMaterialWithFile(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestPart("payload") ZitounaDtos.LearningMaterialRequest request,
            @RequestPart(value = "file", required = false) MultipartFile file
    ) {
        return withVotes(zitounaService.editMaterial(id, request, file, principal), principal);
    }

    @GetMapping("/api/learning-materials/{id}/file-access")
    public FileAccessResponse materialFileAccess(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id
    ) {
        return zitounaService.materialFileAccess(id, principal);
    }

    @GetMapping("/api/faq")
    public Object faq(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Set<Long> tagIds,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        List<ZitounaDtos.FaqResponse> all = zitounaService.listFaq(q, tagIds);
        if (page != null && size != null) {
            return paginate(all, page, size);
        }
        return all;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/admin/faq")
    public ResponseEntity<ZitounaDtos.FaqResponse> createFaq(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ZitounaDtos.FaqRequest request
    ) {
//        adminGuard.requireAdmin(principal.userId());
        /// TODO :  ^FOR SECURITY REASONS WE MIGHT WANT TO BRING THIS BACK !!!
        ZitounaDtos.FaqResponse created = zitounaService.createFaq(request, principal.userId());
        return ResponseEntity.created(URI.create("/api/faq/" + created.id())).body(created);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @RequestMapping(value = "/api/admin/faq/{id}", method = {RequestMethod.PUT, RequestMethod.PATCH})
    public ZitounaDtos.FaqResponse updateFaq(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @RequestBody ZitounaDtos.FaqRequest request
    ) {
        return zitounaService.updateFaq(id, request, principal.userId());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/api/admin/faq/{id}")
    public ResponseEntity<Void> deleteFaq(@PathVariable Long id) {
        zitounaService.deleteFaq(id);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/api/admin/moderation")
    public Object moderationQueue(
            @RequestParam(required = false) Long itemId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Set<String> areas,
            @RequestParam(required = false) Set<Long> tagIds,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
//        adminGuard.requireAdmin(principal.userId());
        /// TODO:  ^FOR SECURITY REASONS WE MIGHT WANT TO BRING THIS BACK !!!
        List<ZitounaDtos.ModerationQueueItem> all = zitounaService.moderationQueue(q, areas, tagIds);
        if (itemId != null) all = all.stream().filter(item -> itemId.equals(item.id())).toList();
        if (page != null && size != null) {
            return paginate(all, page, size);
        }
        return all;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/api/admin/moderation/FORUM/{id}")
    public ResponseEntity<Void> editQueuedForumPost(@PathVariable Long id, @Valid @RequestBody ForumPostCreateDto dto) {
        zitounaService.editQueuedForumPost(id, dto);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/api/admin/moderation/ROADMAP/{id}")
    public ResponseEntity<Void> editQueuedRoadmap(@PathVariable Long id, @Valid @RequestBody RoadmapCreateDto dto) {
        zitounaService.editQueuedRoadmap(id, dto);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/api/admin/moderation/LEARNING_MATERIAL/{id}")
    public ResponseEntity<Void> editQueuedMaterial(@PathVariable Long id,
                                                   @Valid @RequestBody ZitounaDtos.LearningMaterialRequest request) {
        zitounaService.editQueuedMaterial(id, request);
        return ResponseEntity.noContent().build();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/admin/moderation/{area}/{id}/{decision}")
    public ResponseEntity<Void> moderate(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable String area,
            @PathVariable Long id,
            @PathVariable String decision,
            @RequestBody(required = false) ZitounaDtos.ModerationDecisionRequest request
    ) {
        ModerationStatus status = switch (decision.toLowerCase()) {
            case "approve" -> ModerationStatus.APPROVED;
            case "withdraw" -> ModerationStatus.WITHDRAWN;
            case "reject" -> ModerationStatus.REJECTED;
            case "needs-fixing" -> ModerationStatus.NEEDS_FIXING;
            default -> throw new IllegalArgumentException("Unknown moderation decision");
        };
        zitounaService.moderate(principal, area, id, status, request == null ? null : request.note(),
                request == null ? null : request.version());
        return ResponseEntity.noContent().build();
    }
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/api/admin/users/{id}/ban")
    public ResponseEntity<Void> banUser(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id
    ) {
//        adminGuard.requireAdmin(principal.userId());
        zitounaService.setUserBanned(id, true);
        return ResponseEntity.noContent().build();
    }
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/api/admin/users/{id}/ban")
    public ResponseEntity<Void> unbanUser(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id
    ) {
//        adminGuard.requireAdmin(principal.userId());
        zitounaService.setUserBanned(id, false);
        return ResponseEntity.noContent().build();
    }
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/api/admin/forum/replies/{id}")
    public ResponseEntity<Void> deleteComment(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id
    ) {
//        adminGuard.requireAdmin(principal.userId());
        forumReplyService.getById(id);
        forumAttachmentService.deleteForReply(id);
        forumReplyService.delete(id);
        return ResponseEntity.noContent().build();
    }

    private <T> ZitounaDtos.PaginatedResponse<T> paginate(List<T> all, int page, int size) {
        int p = Math.max(0, page);
        int s = Math.max(1, Math.min(size, 100));
        int from = p * s;
        int to = Math.min(from + s, all.size());
        List<T> content = from >= all.size() ? List.of() : all.subList(from, to);
        return new ZitounaDtos.PaginatedResponse<>(content, p, s, (long) all.size());
    }
}
