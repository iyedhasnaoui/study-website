package com.studywebsite.controller;

import com.studywebsite.security.AuthorVisibility;
import com.studywebsite.dto.ForumPostCreateDto;
import com.studywebsite.dto.ForumAttachmentResponseDto;
import com.studywebsite.dto.ForumPostResponseDto;
import com.studywebsite.dto.ForumPostUpdateDto;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.User;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.service.ForumPostService;
import com.studywebsite.service.TagService;
import com.studywebsite.service.media.ForumAttachmentService;
import com.studywebsite.service.media.InvalidForumContributionException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/forum/posts")
@RequiredArgsConstructor
public class ForumPostController {

    private final ForumPostService forumPostService;
    private final ForumAttachmentService forumAttachmentService;
    private final com.studywebsite.security.WriteRateLimiter writeRateLimiter;

    @Autowired(required = false)
    private TagService tagService;

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ForumPostResponseDto> createPost(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ForumPostCreateDto dto) {

        requireTextOrFiles(dto.getContent(), List.of());
        return createPost(dto, principal.userId(), List.of());
    }

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ForumPostResponseDto> createPostWithMedia(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestPart("payload") ForumPostCreateDto dto,
            @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        List<MultipartFile> safeFiles = files == null ? List.of() : files;
        requireTextOrFiles(dto.getContent(), safeFiles);
        return createPost(dto, principal.userId(), safeFiles);
    }

    @GetMapping
    public ResponseEntity<Object> getAll(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<Long> tagIds,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size
    ) {
        List<ForumPost> posts = forumPostService.getAll().stream()
                .filter(post -> isVisibleTo(post, principal))
                .toList();

        if (q != null && !q.isBlank()) {
            String query = q.trim().toLowerCase();
            posts = posts.stream()
                    .filter(p -> p.getTitle() != null && p.getTitle().toLowerCase().contains(query))
                    .collect(Collectors.toList());
        }

        if (tagIds != null && !tagIds.isEmpty()) {
            java.util.Set<Long> requested = java.util.Set.copyOf(tagIds);
            posts = posts.stream()
                    .filter(p -> p.getTags() != null && p.getTags().stream()
                            .map(t -> t.getId()).collect(java.util.stream.Collectors.toSet()).containsAll(requested))
                    .collect(Collectors.toList());
        }

        if (tag != null && !tag.isBlank()) {
            String tagName = tag.trim().toLowerCase();
            posts = posts.stream()
                    .filter(p -> p.getTags() != null && p.getTags().stream()
                            .anyMatch(t -> t.getName() != null && t.getName().toLowerCase().equals(tagName)))
                    .collect(Collectors.toList());
        }

        List<ForumPostResponseDto> dtos = posts.stream().map(post -> toResponseDto(post, isAuthor(post, principal))).collect(Collectors.toList());
        if (page != null && size != null) {
            return ResponseEntity.ok(paginate(dtos, page, size));
        }
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ForumPostResponseDto> getById(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id
    ) {
        ForumPost post = forumPostService.getById(id);
        if (!isVisibleTo(post, principal)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(toResponseDto(post, isAuthor(post, principal)));
    }

    /** Author eligibility is checked before the existing publication/ownership rules. */
    private boolean isVisibleTo(ForumPost post, AuthenticatedUserPrincipal principal) {
        if (!AuthorVisibility.isVisible(post.getAuthor(), principal)) return false;
        // Moderators can inspect content hidden by the author gate in any moderation state.
        if (principal != null && principal.isAdmin()
                && (post.getAuthor() == null || Boolean.TRUE.equals(post.getAuthor().getBanned()))) return true;
        if (post.getModerationStatus() == null
                || post.getModerationStatus() == com.studywebsite.model.ModerationStatus.APPROVED) {
            return true;
        }
        return isAuthor(post, principal);
    }

    private boolean isAuthor(ForumPost post, AuthenticatedUserPrincipal principal) {
        return principal != null && post.getAuthor() != null && principal.userId().equals(post.getAuthor().getId());
    }

    @PreAuthorize("hasAnyRole('VIEWER','CONTRIBUTOR','ADMIN')")
    @PutMapping("/{id}")
    public ResponseEntity<ForumPostResponseDto> update(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ForumPostUpdateDto dto) {

        ForumPost existing = forumPostService.getById(id);
        requireOwner(existing, principal);

        if (existing.getModerationStatus() == com.studywebsite.model.ModerationStatus.REJECTED) {
            throw new InvalidForumContributionException("Rejected posts cannot be edited");
        }

        String baseTitle = existing.getRevisionStatus() == null ? existing.getTitle() : existing.getPendingTitle();
        String baseContent = existing.getRevisionStatus() == null ? existing.getContent() : existing.getPendingContent();
        String title = dto.getTitle() == null ? baseTitle : dto.getTitle().strip();
        String content = dto.getContent() == null ? baseContent : dto.getContent().strip();
        if (title == null || title.length() < 5) {
            throw new InvalidForumContributionException("Post title must contain at least 5 characters");
        }
        if (dto.getContent() != null) {
            if (content.isBlank() && (existing.getAttachments() == null || existing.getAttachments().isEmpty())) {
                throw new InvalidForumContributionException("Write a message or attach a PDF, audio, or video file");
            }
        }

        TagService.AppliedTags selected = dto.getTagSelection() == null || tagService == null ? null
                : tagService.resolveSelection(dto.getTagSelection(), List.of(), existing.getAuthor().getId());
        // Swapping institutions changes the post as well, so the order is compared too
        boolean tagsChanged = selected != null && (!tagIds(selected.tags()).equals(tagIds(existing.reviewTags()))
                || !orderIds(selected.institutionOrder()).equals(institutionOrderIds(existing, true)));

        boolean changed = tagsChanged || !Objects.equals(title, baseTitle) || !Objects.equals(content, baseContent);

        // An approved post (or one with an edit already under review) stays public as published; the edit waits for review.
        if (existing.getRevisionStatus() != null || existing.getModerationStatus() == null
                || existing.getModerationStatus() == com.studywebsite.model.ModerationStatus.APPROVED) {
            if (existing.getRevisionStatus() == null) {
                existing.setPendingTagsSet(false);
                // Readers keep the published dates; a new edit also replaces the note about a rejected one.
                if (existing.getPublishedUpdatedAt() == null) existing.setPublishedUpdatedAt(existing.getUpdatedAt());
                existing.setEditRejectedAt(null);
                existing.setEditRejectionNote(null);
            }
            if (changed) existing.setPendingEditedAt(LocalDateTime.now());
            existing.setPendingTitle(title);
            existing.setPendingContent(content);
            if (selected != null) {
                existing.getPendingTags().clear();
                existing.getPendingTags().addAll(selected.tags());
                existing.getPendingInstitutionOrder().clear();
                existing.getPendingInstitutionOrder().addAll(selected.institutionOrder());
                existing.setPendingHomeInstitution(selected.homeInstitution());
                existing.setPendingPartnerInstitution(selected.partnerInstitution());
                existing.setPendingTagsSet(true);
            }
            existing.setRevisionSubmittedById(principal.userId());
            existing.setRevisionStatus(com.studywebsite.model.ModerationStatus.PENDING);
            existing.setRevisionNote(null);
        } else {
            if (changed) existing.setEditedAt(LocalDateTime.now());
            existing.setPublishedUpdatedAt(null);
            existing.setTitle(title);
            existing.setContent(content);
            if (selected != null) {
                existing.setTags(selected.tags());
                existing.getInstitutionOrder().clear();
                existing.getInstitutionOrder().addAll(selected.institutionOrder());
                existing.setHomeInstitution(selected.homeInstitution());
                existing.setPartnerInstitution(selected.partnerInstitution());
            }
            existing.setModerationStatus(com.studywebsite.model.ModerationStatus.PENDING);
            existing.setModerationNote(null);
        }

        ForumPost saved = forumPostService.create(existing);
        return ResponseEntity.ok(toResponseDto(saved, true));
    }

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id) {
        requireOwner(forumPostService.getById(id), principal);
        forumAttachmentService.deleteForPostTree(id);
        forumPostService.delete(id);
        return ResponseEntity.noContent().build();
    }

    private ForumPostResponseDto toResponseDto(ForumPost p, boolean includeRevision) {
        if (p == null) return null;
        Long authorId = null;
        String authorUsername = null;
        if (p.getAuthor() != null) {
            authorId = p.getAuthor().getId();
            authorUsername = p.getAuthor().getUsername();
        }

        boolean showRevision = includeRevision && p.getRevisionStatus() != null;
        java.util.Set<com.studywebsite.model.ZitounaTag> shownTags = showRevision ? p.reviewTags() : p.getTags();
        return ForumPostResponseDto.builder()
                .id(p.getId())
                .title(showRevision ? p.getPendingTitle() : p.getTitle())
                .content(showRevision ? p.getPendingContent() : p.getContent())
                .authorId(authorId)
                .authorUsername(authorUsername)
                .tags(shownTags == null ? Collections.emptyList() : shownTags.stream()
                        .map(com.studywebsite.model.ZitounaTag::getName)
                        .sorted()
                        .toList())
                .tagItems(com.studywebsite.dto.RoadmapTagDto.listOf(shownTags))
                .institutionOrder(institutionOrderIds(p, showRevision))
                .moderationStatus(showRevision
                        ? p.getRevisionStatus()
                        : (p.getModerationStatus() == null
                                ? com.studywebsite.model.ModerationStatus.APPROVED
                                : p.getModerationStatus()))
                .moderationNote(showRevision ? p.getRevisionNote() : p.getModerationNote())
                .attachments(p.getAttachments() == null ? List.of() : p.getAttachments().stream()
                        .map(ForumAttachmentResponseDto::from)
                        .toList())
                .createdAt(p.getCreatedAt())
                .updatedAt(showRevision ? p.getUpdatedAt() : p.publicUpdatedAt())
                // An edit under review is not an edit of what other readers see.
                .editedAt(showRevision && p.getPendingEditedAt() != null ? p.getPendingEditedAt() : p.getEditedAt())
                .editRejectedAt(includeRevision ? p.getEditRejectedAt() : null)
                .editRejectionNote(includeRevision ? p.getEditRejectionNote() : null)
                .replyCount(p.getReplies() == null ? 0 : (int) p.getReplies().stream()
                        .filter(reply -> AuthorVisibility.isVisible(reply.getAuthor()))
                        .count())
                .build();
    }

    private ResponseEntity<ForumPostResponseDto> createPost(
            ForumPostCreateDto dto,
            Long userId,
            List<MultipartFile> files
    ) {
        writeRateLimiter.check(com.studywebsite.security.WriteRateLimiter.Action.POST, userId);
        ForumPost toSave = new ForumPost();
        toSave.setTitle(dto.getTitle().strip());
        toSave.setContent(dto.getContent() == null ? "" : dto.getContent().strip());
        User author = new User();
        author.setId(userId);
        toSave.setAuthor(author);
        toSave.setModerationStatus(com.studywebsite.model.ModerationStatus.PENDING);

        if (tagService != null) {
            TagService.AppliedTags selected = tagService.resolveSelection(dto.getTagSelection(), dto.getTags(), userId);
            toSave.setTags(selected.tags());
            toSave.setInstitutionOrder(new java.util.ArrayList<>(selected.institutionOrder()));
            toSave.setHomeInstitution(selected.homeInstitution());
            toSave.setPartnerInstitution(selected.partnerInstitution());
        }

        ForumPost saved = forumPostService.create(toSave);
        saved.getAttachments().addAll(forumAttachmentService.attachToPost(saved, files));
        ForumPostResponseDto response = toResponseDto(saved, false);
        return ResponseEntity.created(URI.create("/api/forum/posts/" + saved.getId())).body(response);
    }

    private static List<Long> orderIds(List<com.studywebsite.model.ZitounaTag> order) {
        return order == null ? List.of() : order.stream().map(com.studywebsite.model.ZitounaTag::getId).toList();
    }

    /**
     * The post's institutions in their saved order (the revision's when it carries its own tags and is wanted).
     * Posts saved before the order existed fall back to their home and partner institutions.
     */
    private static List<Long> institutionOrderIds(ForumPost p, boolean revision) {
        boolean pending = revision && p.hasRevisionTags();
        List<Long> ids = orderIds(pending ? p.getPendingInstitutionOrder() : p.getInstitutionOrder());
        if (!ids.isEmpty()) return ids;
        com.studywebsite.model.ZitounaTag home = pending ? p.getPendingHomeInstitution() : p.getHomeInstitution();
        com.studywebsite.model.ZitounaTag partner = pending ? p.getPendingPartnerInstitution() : p.getPartnerInstitution();
        return java.util.stream.Stream.of(home, partner).filter(Objects::nonNull)
                .map(com.studywebsite.model.ZitounaTag::getId).toList();
    }

    private static java.util.Set<Long> tagIds(java.util.Set<com.studywebsite.model.ZitounaTag> tags) {
        return tags == null ? java.util.Set.of() : tags.stream()
                .map(com.studywebsite.model.ZitounaTag::getId)
                .collect(Collectors.toSet());
    }

    private void requireTextOrFiles(String content, List<MultipartFile> files) {
        if ((content == null || content.isBlank()) && files.isEmpty()) {
            throw new InvalidForumContributionException("Write a message or attach a PDF, audio, or video file");
        }
    }

    /** Admins may act on anyone's content; everyone else only on their own. */
    private void requireOwner(ForumPost post, AuthenticatedUserPrincipal principal) {
        if (principal.isAdmin()) {
            return;
        }
        if (post.getAuthor() == null || !principal.userId().equals(post.getAuthor().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author can change this post");
        }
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

