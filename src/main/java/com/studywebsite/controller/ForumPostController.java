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
import com.studywebsite.service.ZitounaService;
import com.studywebsite.service.roadmap.RoadmapLinkService;
import com.studywebsite.dto.RoadmapGraphSaveDto;
import com.studywebsite.dto.zitouna.ZitounaDtos;
import com.studywebsite.model.RoadmapLinkTarget;
import com.studywebsite.model.RoadmapNodeLink;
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
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/forum/posts")
@RequiredArgsConstructor
public class ForumPostController {

    private final ForumPostService forumPostService;
    private final ForumAttachmentService forumAttachmentService;
    private final com.studywebsite.security.WriteRateLimiter writeRateLimiter;
    private final RoadmapLinkService linkService;
    private final ZitounaService zitounaService;
    private final com.studywebsite.service.vote.VoteService voteService;

    @Autowired(required = false)
    private TagService tagService;

    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ForumPostResponseDto> createPost(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @Valid @RequestBody ForumPostCreateDto dto) {

        requireTextOrFiles(dto.getContent(), List.of());
        return createPost(dto, principal, List.of());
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
        return createPost(dto, principal, safeFiles);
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

        // One lookup for the link titles of every post shown
        Map<String, RoadmapLinkService.Resolution> resolved = resolveLinks(posts, principal);
        Map<Long, com.studywebsite.service.vote.VoteService.Tally> votes = tallies(posts, principal);
        List<ForumPostResponseDto> dtos = posts.stream()
                .map(post -> toResponseDto(post, isAuthor(post, principal), resolved, votes))
                .collect(Collectors.toList());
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
        return ResponseEntity.ok(toResponseDto(post, isAuthor(post, principal), principal));
    }

    /**
     * Published content a post can link to (the link picker): with {@code allTags} false, only content
     * sharing at least one of {@code tagIds} (the tags picked in the form). Never the post itself.
     */
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @GetMapping("/link-candidates")
    public ResponseEntity<List<LinkCandidate>> linkCandidates(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "type", required = false) RoadmapLinkTarget type,
            @RequestParam(name = "tagIds", required = false) List<Long> tagIds,
            @RequestParam(name = "allTags", defaultValue = "false") boolean allTags,
            @RequestParam(name = "postId", required = false) Long postId) {
        java.util.Set<Long> postTags = tagIds == null ? java.util.Set.of() : java.util.Set.copyOf(tagIds);
        if (!allTags && postTags.isEmpty()) return ResponseEntity.ok(List.of());
        java.util.Set<String> areas = type == null ? java.util.Set.of() : java.util.Set.of(feedArea(type));
        List<LinkCandidate> candidates = zitounaService.feed(query, areas, java.util.Set.of()).stream()
                .filter(item -> !("FORUM".equals(item.area()) && item.id().equals(postId)))
                .filter(item -> allTags || item.tags().stream().anyMatch(tag -> postTags.contains(tag.id())))
                .limit(MAX_LINK_CANDIDATES)
                .map(item -> new LinkCandidate(linkTarget(item.area()), item.id(), item.title(),
                        item.tags().stream().map(ZitounaDtos.TagResponse::name).toList()))
                .toList();
        return ResponseEntity.ok(candidates);
    }

    public record LinkCandidate(RoadmapLinkTarget targetType, Long targetId, String title, List<String> tags) {
    }

    private static final int MAX_LINK_CANDIDATES = 20;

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
            if (content.isBlank() && (existing.getAttachments() == null || existing.getAttachments().stream()
                    .allMatch(com.studywebsite.model.ForumAttachment::isPendingRemove))) {
                throw new InvalidForumContributionException("Write a message or attach a PDF, audio, or video file");
            }
        }

        TagService.AppliedTags selected = dto.getTagSelection() == null || tagService == null ? null
                : tagService.resolveSelection(dto.getTagSelection(), List.of(), existing.getAuthor().getId());
        // Swapping institutions changes the post as well, so the order is compared too
        boolean tagsChanged = selected != null && (!tagIds(selected.tags()).equals(tagIds(existing.reviewTags()))
                || !orderIds(selected.institutionOrder()).equals(institutionOrderIds(existing, true)));

        // Links: the edit's own when it already changed them, else the published ones
        List<RoadmapNodeLink> baseLinks = existing.reviewLinks();
        List<RoadmapNodeLink> links = dto.getLinks() == null ? null : normalizeLinks(dto.getLinks());
        if (links != null) {
            linkService.checkNewPostTargets(existing.getId(), links, baseLinks, principal,
                    InvalidForumContributionException::new);
        }
        boolean linksChanged = links != null && !links.equals(baseLinks);

        boolean changed = tagsChanged || linksChanged
                || !Objects.equals(title, baseTitle) || !Objects.equals(content, baseContent);

        // An approved post (or one with an edit already under review) stays public as published; the edit waits for review.
        if (editsAwaitReview(existing)) {
            beginRevision(existing, principal);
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
            if (links != null) {
                existing.getPendingLinks().clear();
                existing.getPendingLinks().addAll(links);
                existing.setPendingLinksSet(true);
            }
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
            if (links != null) {
                existing.getLinks().clear();
                existing.getLinks().addAll(links);
            }
            existing.setModerationStatus(com.studywebsite.model.ModerationStatus.PENDING);
            existing.setModerationNote(null);
        }

        ForumPost saved = forumPostService.create(existing);
        return ResponseEntity.ok(toResponseDto(saved, true, principal));
    }

    /**
     * Adds files to a post. On an approved post they wait for review with the edit (only the uploader and
     * admins can open them meanwhile); on a post not approved yet they are part of it right away.
     */
    @PreAuthorize("hasAnyRole('CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping(value = "/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ForumPostResponseDto> addAttachments(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        ForumPost post = editablePost(id, principal);
        writeRateLimiter.check(com.studywebsite.security.WriteRateLimiter.Action.POST, principal.userId());
        boolean pending = editsAwaitReview(post);
        forumAttachmentService.addToPost(post, files, pending);
        markFilesChanged(post, principal, pending);
        return ResponseEntity.ok(toResponseDto(forumPostService.create(post), true, principal));
    }

    /** Removes a file; from an approved post only once the edit is approved. */
    @PreAuthorize("hasAnyRole('VIEWER','CONTRIBUTOR','ADMIN')")
    @Transactional
    @DeleteMapping("/{id}/attachments/{attachmentId}")
    public ResponseEntity<ForumPostResponseDto> removeAttachment(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long attachmentId) {
        ForumPost post = editablePost(id, principal);
        boolean pending = editsAwaitReview(post);
        String content = pending && post.getRevisionStatus() != null ? post.getPendingContent() : post.getContent();
        long remaining = post.getAttachments().stream()
                .filter(attachment -> !attachment.isPendingRemove() && !attachment.getId().equals(attachmentId))
                .count();
        if ((content == null || content.isBlank()) && remaining == 0) {
            throw new InvalidForumContributionException("Write a message or attach a PDF, audio, or video file");
        }
        forumAttachmentService.removeFromPost(post, attachmentId, pending);
        markFilesChanged(post, principal, pending);
        return ResponseEntity.ok(toResponseDto(forumPostService.create(post), true, principal));
    }

    /** Takes back a removal that waits for review. */
    @PreAuthorize("hasAnyRole('VIEWER','CONTRIBUTOR','ADMIN')")
    @Transactional
    @PostMapping("/{id}/attachments/{attachmentId}/keep")
    public ResponseEntity<ForumPostResponseDto> keepAttachment(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long attachmentId) {
        ForumPost post = editablePost(id, principal);
        forumAttachmentService.keepOnPost(post, attachmentId);
        markFilesChanged(post, principal, editsAwaitReview(post));
        return ResponseEntity.ok(toResponseDto(forumPostService.create(post), true, principal));
    }

    private ForumPost editablePost(Long id, AuthenticatedUserPrincipal principal) {
        ForumPost post = forumPostService.getById(id);
        requireOwner(post, principal);
        if (post.getModerationStatus() == com.studywebsite.model.ModerationStatus.REJECTED) {
            throw new InvalidForumContributionException("Rejected posts cannot be edited");
        }
        return post;
    }

    /** Edits of an approved post (or of one with an edit already under review) wait for review. */
    private static boolean editsAwaitReview(ForumPost post) {
        return post.getRevisionStatus() != null || post.getModerationStatus() == null
                || post.getModerationStatus() == com.studywebsite.model.ModerationStatus.APPROVED;
    }

    /** Opens (or reopens) the edit under review; the published post stays as it is. */
    private static void beginRevision(ForumPost post, AuthenticatedUserPrincipal principal) {
        if (post.getRevisionStatus() == null) {
            post.setPendingTagsSet(false);
            post.setPendingLinksSet(false);
            // Readers keep the published dates; a new edit also replaces the note about a rejected one.
            if (post.getPublishedUpdatedAt() == null) post.setPublishedUpdatedAt(post.getUpdatedAt());
            post.setEditRejectedAt(null);
            post.setEditRejectionNote(null);
            post.setApprovalNote(null);
            post.setPendingTitle(post.getTitle());
            post.setPendingContent(post.getContent());
        }
        post.setRevisionSubmittedById(principal.userId());
        post.setRevisionStatus(com.studywebsite.model.ModerationStatus.PENDING);
        post.setRevisionNote(null);
    }

    /**
     * A change of files sends the post (or its edit) back to review. The changed date also moves the post's
     * version, so an admin holding an older copy of the queue cannot approve files they have not seen.
     */
    private static void markFilesChanged(ForumPost post, AuthenticatedUserPrincipal principal, boolean pending) {
        if (pending) {
            beginRevision(post, principal);
            post.setPendingEditedAt(LocalDateTime.now());
        } else {
            post.setEditedAt(LocalDateTime.now());
            post.setPublishedUpdatedAt(null);
            post.setModerationStatus(com.studywebsite.model.ModerationStatus.PENDING);
            post.setModerationNote(null);
        }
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

    private ForumPostResponseDto toResponseDto(ForumPost p, boolean includeRevision, AuthenticatedUserPrincipal principal) {
        List<ForumPost> one = p == null ? List.of() : List.of(p);
        return toResponseDto(p, includeRevision, resolveLinks(one, principal), tallies(one, principal));
    }

    /** Upvotes of the published posts among {@code posts}, in one lookup. */
    private Map<Long, com.studywebsite.service.vote.VoteService.Tally> tallies(List<ForumPost> posts,
                                                                             AuthenticatedUserPrincipal principal) {
        List<Long> ids = posts.stream()
                .filter(post -> com.studywebsite.service.vote.VoteService.published(post.getModerationStatus()))
                .map(ForumPost::getId)
                .toList();
        return ids.isEmpty() ? Map.of()
                : voteService.tallies(com.studywebsite.model.VoteTarget.FORUM_POST, ids, principal);
    }

    /** Current titles of the posts' inside links (published and under review), as the viewer may see them. */
    private Map<String, RoadmapLinkService.Resolution> resolveLinks(List<ForumPost> posts,
                                                                    AuthenticatedUserPrincipal principal) {
        List<RoadmapNodeLink> links = posts.stream()
                .flatMap(post -> java.util.stream.Stream.concat(post.getLinks().stream(), post.getPendingLinks().stream()))
                .filter(RoadmapNodeLink::isInternal)
                .toList();
        return links.isEmpty() ? Map.of() : linkService.resolve(links, principal);
    }

    private List<RoadmapNodeLink> normalizeLinks(List<RoadmapGraphSaveDto.LinkInput> inputs) {
        return RoadmapLinkService.normalizeForPost(inputs, InvalidForumContributionException::new);
    }

    private ForumPostResponseDto toResponseDto(ForumPost p, boolean includeRevision,
                                               Map<String, RoadmapLinkService.Resolution> resolvedLinks,
                                               Map<Long, com.studywebsite.service.vote.VoteService.Tally> votes) {
        if (p == null) return null;
        // Only a published post has votes; null tells the client there is nothing to upvote.
        com.studywebsite.service.vote.VoteService.Tally tally = votes.get(p.getId());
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
                // Readers see the published files; the author also sees what the edit under review adds or removes.
                .attachments(p.getAttachments() == null ? List.of() : p.getAttachments().stream()
                        .filter(attachment -> showRevision || !attachment.isPendingAdd())
                        .map(attachment -> ForumAttachmentResponseDto.from(attachment, showRevision))
                        .toList())
                .links(RoadmapLinkService.toDtos(showRevision ? p.reviewLinks() : p.getLinks(), resolvedLinks))
                .createdAt(p.getCreatedAt())
                .updatedAt(showRevision ? p.getUpdatedAt() : p.publicUpdatedAt())
                // An edit under review is not an edit of what other readers see.
                .editedAt(showRevision && p.getPendingEditedAt() != null ? p.getPendingEditedAt() : p.getEditedAt())
                .editRejectedAt(includeRevision ? p.getEditRejectedAt() : null)
                .editRejectionNote(includeRevision ? p.getEditRejectionNote() : null)
                .approvalNote(includeRevision ? p.getApprovalNote() : null)
                .pendingRevision(showRevision)
                .replyCount(p.getReplies() == null ? 0 : (int) p.getReplies().stream()
                        .filter(reply -> AuthorVisibility.isVisible(reply.getAuthor()))
                        .count())
                .upvotes(tally == null ? null : tally.upvotes())
                .upvoted(tally != null && tally.upvoted())
                .build();
    }

    private ResponseEntity<ForumPostResponseDto> createPost(
            ForumPostCreateDto dto,
            AuthenticatedUserPrincipal principal,
            List<MultipartFile> files
    ) {
        Long userId = principal.userId();
        // Checked before the rate limit and any upload, so a bad link costs nothing
        List<RoadmapNodeLink> links = normalizeLinks(dto.getLinks());
        linkService.checkNewPostTargets(null, links, List.of(), principal, InvalidForumContributionException::new);
        writeRateLimiter.check(com.studywebsite.security.WriteRateLimiter.Action.POST, userId);
        ForumPost toSave = new ForumPost();
        toSave.setTitle(dto.getTitle().strip());
        toSave.setContent(dto.getContent() == null ? "" : dto.getContent().strip());
        User author = new User();
        author.setId(userId);
        toSave.setAuthor(author);
        toSave.setModerationStatus(com.studywebsite.model.ModerationStatus.PENDING);
        toSave.setLinks(new java.util.ArrayList<>(links));

        if (tagService != null) {
            TagService.AppliedTags selected = tagService.resolveSelection(dto.getTagSelection(), dto.getTags(), userId);
            toSave.setTags(selected.tags());
            toSave.setInstitutionOrder(new java.util.ArrayList<>(selected.institutionOrder()));
            toSave.setHomeInstitution(selected.homeInstitution());
            toSave.setPartnerInstitution(selected.partnerInstitution());
        }

        ForumPost saved = forumPostService.create(toSave);
        saved.getAttachments().addAll(forumAttachmentService.attachToPost(saved, files));
        ForumPostResponseDto response = toResponseDto(saved, false, principal);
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

