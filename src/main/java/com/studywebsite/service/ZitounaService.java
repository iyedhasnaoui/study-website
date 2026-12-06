package com.studywebsite.service;

import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.model.ResourceType;
import java.nio.file.Path;
import com.studywebsite.service.media.ThumbnailService;
import com.studywebsite.security.CurrentUser;
import com.studywebsite.dto.FileAccessResponse;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.service.files.FileUrlSigner;
import com.studywebsite.service.media.FileScanner;
import java.time.Instant;
import com.studywebsite.security.AuthorVisibility;
import com.studywebsite.dto.ForumPostCreateDto;
import com.studywebsite.dto.RoadmapCreateDto;
import com.studywebsite.dto.zitouna.ZitounaDtos;
import com.studywebsite.model.*;
import com.studywebsite.repository.*;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class ZitounaService {
    private final ForumPostRepository forumPostRepository;
    private final RoadmapRepository roadmapRepository;
    private final ResourceRepository resourceRepository;
    private final FaqEntryRepository faqEntryRepository;
    private final ZitounaTagRepository zitounaTagRepository;
    private final UserRepository userRepository;
    private final TagService tagService;
    private final LearningMaterialStorageService materialStorageService;
    private final FileScanner fileScanner;
    private final FileUrlSigner fileUrlSigner;
    private final ThumbnailService thumbnailService;

    @Transactional(readOnly = true)
    public List<ZitounaDtos.FeedItemResponse> feed(String query, Set<String> requestedAreas, Set<Long> tagIds) {
        String cleanQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Set<String> areas = requestedAreas == null ? Set.of() : requestedAreas;
        Set<Long> requestedTags = tagIds == null ? Set.of() : tagIds;

        Stream<ZitounaDtos.FeedItemResponse> forum = forumPostRepository.findAll().stream()
                .filter(post -> AuthorVisibility.isVisible(post.getAuthor()))
                .filter(post -> isPublished(post.getModerationStatus()))
                .filter(post -> matchesTags(post.getTags(), requestedTags))
                .map(post -> new ZitounaDtos.FeedItemResponse(
                        "FORUM", post.getId(), post.getTitle(), excerpt(post.getContent()),
                        userId(post.getAuthor()), username(post.getAuthor()), latest(post.getUpdatedAt(), post.getCreatedAt()),
                        effectiveStatus(post.getModerationStatus()), tags(post.getTags())));

        Stream<ZitounaDtos.FeedItemResponse> roadmaps = roadmapRepository.findAll().stream()
                .filter(roadmap -> AuthorVisibility.isVisible(roadmap.getAuthor()))
                .filter(roadmap -> isPublished(roadmap.getModerationStatus()))
                .filter(roadmap -> matchesTags(roadmap.getTags(), requestedTags))
                .map(roadmap -> new ZitounaDtos.FeedItemResponse(
                        "ROADMAP", roadmap.getId(), roadmap.getTitle(), excerpt(roadmap.getDescription()),
                        userId(roadmap.getAuthor()), username(roadmap.getAuthor()), latest(roadmap.getUpdatedAt(), roadmap.getCreatedAt()),
                        effectiveStatus(roadmap.getModerationStatus()), tags(roadmap.getTags())));

        Stream<ZitounaDtos.FeedItemResponse> materials = resourceRepository.findAll().stream()
                .filter(resource -> AuthorVisibility.isVisible(resource.getAuthor()))
                .filter(resource -> isPublished(resource.getModerationStatus()))
                .filter(resource -> matchesTags(resource.getTags(), requestedTags))
                .map(resource -> new ZitounaDtos.FeedItemResponse(
                        "LEARNING_MATERIAL", resource.getId(), resource.getTitle(), excerpt(resource.getDescription()),
                        userId(resource.getAuthor()), username(resource.getAuthor()), latest(resource.getUpdatedAt(), resource.getCreatedAt()),
                        effectiveStatus(resource.getModerationStatus()), tags(resource.getTags())));

        Stream<ZitounaDtos.FeedItemResponse> faq = faqEntryRepository.findByPublishedTrueOrderByUpdatedAtDesc().stream()
                .filter(entry -> matchesTags(entry.getTags(), requestedTags))
                .map(entry -> new ZitounaDtos.FeedItemResponse(
                        "FAQ", entry.getId(), entry.getQuestion(), excerpt(entry.getAnswer()), null, "IAC admins",
                        latest(entry.getUpdatedAt(), entry.getCreatedAt()), ModerationStatus.APPROVED, tags(entry.getTags())));

        Predicate<ZitounaDtos.FeedItemResponse> areaFilter = item -> areas.isEmpty() || areas.contains(item.area());
        Predicate<ZitounaDtos.FeedItemResponse> textFilter = item -> cleanQuery.isBlank()
                || contains(item.title(), cleanQuery) || contains(item.excerpt(), cleanQuery)
                || item.tags().stream().anyMatch(tag -> contains(tag.name(), cleanQuery) || tag.aliases().stream().anyMatch(alias -> contains(alias, cleanQuery)));

        return Stream.of(forum, roadmaps, materials, faq)
                .flatMap(stream -> stream)
                .filter(areaFilter)
                .filter(textFilter)
                .sorted(Comparator.comparing(ZitounaDtos.FeedItemResponse::updatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    @Transactional
    public ZitounaDtos.LearningMaterialResponse submitMaterial(
            ZitounaDtos.LearningMaterialRequest request,
            MultipartFile file,
            Long userId
    ) {
        User author = userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("User not found"));
        requireActive(author);
        TagService.AppliedTags selection = tagService.resolveSelection(request.tags(), List.of(), userId);
        LearningMaterialStorageService.StoredMaterial stored = materialStorageService.store(file, request.type());
        // Fail closed: an infected or unscannable upload aborts the transaction, which also deletes the stored file.
        fileScanner.requireClean(file);
        // Best effort: a missing thumbnail only means the card shows a placeholder.
        String thumbnail = request.type() == ResourceType.PDF ? thumbnailService.generate(Path.of(stored.path())) : null;

        Resource material = Resource.builder()
                .author(author)
                .title(request.title().trim())
                .description(clean(request.description()))
                .type(request.type())
                .path(stored.path())
                .originalFilename(stored.originalFilename())
                .contentType(stored.contentType())
                .sizeBytes(stored.sizeBytes())
                .scanStatus(ScanStatus.CLEAN)
                .thumbnailFilename(thumbnail)
                .gradeNote(clean(request.gradeNote()))
                .solutionApproach(clean(request.solutionApproach()))
                .methodUsed(clean(request.methodUsed()))
                .roadmapFollowed(clean(request.roadmapFollowed()))
                .moderationStatus(ModerationStatus.PENDING)
                .tags(selection.tags())
                .build();
        return materialResponse(resourceRepository.save(material));
    }

    @Transactional(readOnly = true)
    public List<ZitounaDtos.LearningMaterialResponse> listMaterials(boolean includePending, Long userId) {
        return listMaterials(includePending, userId, null, null);
    }

    @Transactional(readOnly = true)
    public List<ZitounaDtos.LearningMaterialResponse> listMaterials(boolean includePending, Long userId, String query, Set<Long> tagIds) {
        String cleanQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Set<Long> requestedTags = tagIds == null ? Set.of() : tagIds;

        return resourceRepository.findAll().stream()
                .filter(material -> AuthorVisibility.isVisible(material.getAuthor()))
                .filter(material -> isPublished(material.getModerationStatus())
                        || (includePending && material.getAuthor() != null && Objects.equals(material.getAuthor().getId(), userId)))
                .filter(material -> cleanQuery.isBlank() || contains(material.getTitle(), cleanQuery) || contains(material.getDescription(), cleanQuery))
                .filter(material -> requestedTags.isEmpty() || matchesTags(material.getTags(), requestedTags))
                .sorted(Comparator.comparing(Resource::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::materialResponse)
                .toList();
    }

    @Transactional
    public void deleteLearningMaterial(Long id) {
        Resource material = resourceRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        // Delete the stored file from disk
        if (material.getPath() != null) {
            materialStorageService.delete(material.getPath());
        }
        thumbnailService.delete(material.getThumbnailFilename());
        resourceRepository.delete(material);
    }

    /** One material for the viewer: published ones for everyone, unpublished only for their author or an admin. */
    @Transactional(readOnly = true)
    public ZitounaDtos.LearningMaterialResponse getMaterial(Long id, AuthenticatedUserPrincipal principal) {
        return materialResponse(requireMaterial(id, principal));
    }

    /**
     * Signed links to a material's file. Needs an account, the same visibility as the material itself, and a clean scan.
     * Downloads are only offered once the material is approved.
     */
    @Transactional(readOnly = true)
    public FileAccessResponse materialFileAccess(Long id, AuthenticatedUserPrincipal principal) {
        Resource material = requireMaterial(id, principal);
        if (material.getScanStatus() != ScanStatus.CLEAN) {
            throw new EntityNotFoundException("Learning material not found");
        }
        Instant expires = fileUrlSigner.expiryFromNow();
        String download = isPublished(material.getModerationStatus())
                ? fileUrlSigner.url(FileUrlSigner.MATERIAL, id, FileUrlSigner.ATTACHMENT, expires) : null;
        return new FileAccessResponse(fileUrlSigner.url(FileUrlSigner.MATERIAL, id, FileUrlSigner.INLINE, expires), download, expires);
    }

    /** The material whose file the caller may read: published, or unpublished and owned by the caller (admins: any). */
    @Transactional(readOnly = true)
    public Resource requireMaterial(Long id, AuthenticatedUserPrincipal principal) {
        Resource material = resourceRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        boolean admin = principal != null && principal.isAdmin();
        boolean author = principal != null && material.getAuthor() != null
                && Objects.equals(material.getAuthor().getId(), principal.userId());
        if (!admin && (!AuthorVisibility.isVisible(material.getAuthor(), principal)
                || !(isPublished(material.getModerationStatus()) || author))) {
            throw new EntityNotFoundException("Learning material not found");
        }
        return material;
    }

    @Transactional(readOnly = true)
    public List<ZitounaDtos.FaqResponse> listFaq(String query, Set<Long> tagIds) {
        String cleanQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Set<Long> requestedTags = tagIds == null ? Set.of() : tagIds;
        return faqEntryRepository.findByPublishedTrueOrderByUpdatedAtDesc().stream()
                .filter(entry -> matchesTags(entry.getTags(), requestedTags))
                .filter(entry -> cleanQuery.isBlank() || contains(entry.getQuestion(), cleanQuery) || contains(entry.getAnswer(), cleanQuery)
                        || tags(entry.getTags()).stream().anyMatch(tag -> contains(tag.name(), cleanQuery)
                        || tag.aliases().stream().anyMatch(alias -> contains(alias, cleanQuery))))
                .map(this::faqResponse).toList();
    }

    @Transactional
    public ZitounaDtos.FaqResponse createFaq(ZitounaDtos.FaqRequest request, Long userId) {
        Set<ZitounaTag> resolvedTags = tagService.resolveSelection(request.tags(), List.of(), userId).tags();

        FaqEntry faq = FaqEntry.builder()
                .question(request.question())
                .answer(request.answer())
                .published(request.published() != null ? request.published() : true)
                .tags(resolvedTags)
                .build();

        FaqEntry saved = faqEntryRepository.save(faq);
        return faqResponse(saved); // Fix: Use unified mapping method
    }

    @Transactional
    public ZitounaDtos.FaqResponse updateFaq(Long id, ZitounaDtos.FaqRequest request, Long userId) {
        FaqEntry faq = faqEntryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "FAQ entry not found"));

        if (request.question() != null) faq.setQuestion(request.question());
        if (request.answer() != null) faq.setAnswer(request.answer());
        if (request.published() != null) faq.setPublished(request.published());

        if (request.tags() != null) {
            faq.setTags(tagService.resolveSelection(request.tags(), List.of(), userId).tags());
        }

        FaqEntry updatedFaq = faqEntryRepository.save(faq);
        return faqResponse(updatedFaq); // Fix: Use unified mapping method
    }

    @Transactional
    public void deleteFaq(Long id) {
        if (!faqEntryRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "FAQ entry not found");
        }
        faqEntryRepository.deleteById(id);
    }

    @Transactional(readOnly = true)
    public List<ZitounaDtos.ModerationQueueItem> moderationQueue(String query, Set<String> requestedAreas, Set<Long> tagIds) {
        String cleanQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Set<String> areas = requestedAreas == null ? Set.of() : requestedAreas;
        Set<Long> requestedTags = tagIds == null ? Set.of() : tagIds;

        Stream<ZitounaDtos.ModerationQueueItem> forum = forumPostRepository.findAll().stream()
                .filter(post -> needsReview(post.getModerationStatus()) || needsReview(post.getRevisionStatus()))
                // A pending revision is searched by the text under review, not the published text.
                .filter(post -> matchesQueueFilters(post.getTags(), requestedTags, cleanQuery,
                        post.getRevisionStatus() == null ? post.getTitle() : post.getPendingTitle(),
                        post.getRevisionStatus() == null ? post.getContent() : post.getPendingContent()))
                .map(post -> queueItem("FORUM", post.getId(),
                        post.getRevisionStatus() == null ? post.getTitle() : post.getPendingTitle(), post.getAuthor(),
                        post.getRevisionStatus() == null ? post.getModerationStatus() : post.getRevisionStatus(),
                        post.getUpdatedAt(), forumReviewDetails(post), post.getTags()));
        Stream<ZitounaDtos.ModerationQueueItem> roadmaps = roadmapRepository.findAll().stream()
                .filter(roadmap -> needsReview(roadmap.getModerationStatus()))
                .filter(roadmap -> matchesQueueFilters(roadmap.getTags(), requestedTags, cleanQuery,
                        roadmap.getTitle(), roadmap.getDescription()))
                .map(roadmap -> queueItem("ROADMAP", roadmap.getId(), roadmap.getTitle(), roadmap.getAuthor(),
                        roadmap.getModerationStatus(), roadmap.getCreatedAt(), Map.of("version", roadmap.getVersion(),
                                "description", safe(roadmap.getDescription()),
                                "tags", roadmap.getTags().stream().map(ZitounaTag::getName).sorted().toList()),
                        roadmap.getTags()));
        Stream<ZitounaDtos.ModerationQueueItem> materials = resourceRepository.findAll().stream()
                .filter(material -> needsReview(material.getModerationStatus()))
                .filter(material -> matchesQueueFilters(material.getTags(), requestedTags, cleanQuery,
                        material.getTitle(), material.getDescription()))
                .map(material -> queueItem("LEARNING_MATERIAL", material.getId(), material.getTitle(), material.getAuthor(),
                        material.getModerationStatus(), material.getCreatedAt(), Map.of(
                                "description", safe(material.getDescription()),
                                "type", material.getType().name(),
                                "tags", material.getTags().stream().map(ZitounaTag::getName).sorted().toList(),
                                "grade", safe(material.getGradeNote()),
                                "solutionApproach", safe(material.getSolutionApproach()),
                                "method", safe(material.getMethodUsed()),
                                "roadmap", safe(material.getRoadmapFollowed()),
                                "filename", safe(material.getOriginalFilename()),
                                "reviewFiles", List.of(reviewFile(material.getOriginalFilename(),
                                        "/api/admin/previews/material-files/" + material.getId(),
                                        material.getContentType(), material.getSizeBytes()))), material.getTags()));
        return Stream.of(forum, roadmaps, materials).flatMap(stream -> stream)
                .filter(item -> areas.isEmpty() || areas.contains(item.area()))
                .sorted(Comparator.comparing(ZitounaDtos.ModerationQueueItem::submittedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /** Admin edit of a queued forum post; the moderation status is left untouched. */
    @Transactional
    public void editQueuedForumPost(Long id, ForumPostCreateDto dto) {
        ForumPost post = forumPostRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Forum post not found"));
        requireQueued(needsReview(post.getModerationStatus()) || needsReview(post.getRevisionStatus()));
        String content = dto.getContent() == null ? "" : dto.getContent().strip();
        if (content.isBlank() && post.getAttachments().isEmpty()) {
            throw new IllegalArgumentException("Write a message or attach a PDF, audio, or video file");
        }
        TagService.AppliedTags selected = tagService.resolveSelection(dto.getTagSelection(), dto.getTags(), userId(post.getAuthor()));
        if (post.getRevisionStatus() != null) {
            post.setPendingTitle(dto.getTitle().strip());
            post.setPendingContent(content);
        } else {
            post.setTitle(dto.getTitle().strip());
            post.setContent(content);
        }
        post.setTags(selected.tags());
        post.setHomeInstitution(selected.homeInstitution());
        post.setPartnerInstitution(selected.partnerInstitution());
        forumPostRepository.save(post);
    }

    @Transactional
    public void editQueuedRoadmap(Long id, RoadmapCreateDto dto) {
        Roadmap roadmap = roadmapRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Roadmap not found"));
        requireQueued(needsReview(roadmap.getModerationStatus()));
        TagService.AppliedTags selected = tagService.resolveSelection(dto.getTagSelection(), List.of(), userId(roadmap.getAuthor()));
        roadmap.setTitle(dto.getTitle().strip());
        roadmap.setDescription(dto.getDescription());
        roadmap.setTags(selected.tags());
        roadmapRepository.save(roadmap);
    }

    /** The uploaded file (and therefore the type) cannot be replaced here. */
    @Transactional
    public void editQueuedMaterial(Long id, ZitounaDtos.LearningMaterialRequest request) {
        Resource material = resourceRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        requireQueued(needsReview(material.getModerationStatus()));
        TagService.AppliedTags selected = tagService.resolveSelection(request.tags(), List.of(), userId(material.getAuthor()));
        material.setTitle(request.title().trim());
        material.setDescription(clean(request.description()));
        material.setGradeNote(clean(request.gradeNote()));
        material.setSolutionApproach(clean(request.solutionApproach()));
        material.setMethodUsed(clean(request.methodUsed()));
        material.setRoadmapFollowed(clean(request.roadmapFollowed()));
        material.setTags(selected.tags());
        resourceRepository.save(material);
    }

    private void requireQueued(boolean queued) {
        if (!queued) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only submissions in the moderation queue can be edited");
    }

    /** Rejects a tag and removes it from queued content, which must then be re-tagged before it can be accepted. */
    @Transactional
    public ZitounaDtos.TagResponse rejectTag(Long tagId, ZitounaDtos.ModerationDecisionRequest request) {
        replaceTag(Set.of(tagId), null, true);
        return tagService.reject(tagId, request);
    }

    /**
     * Merges tags and repoints ALL content that used a merged-away tag (queued and published, plus FAQ entries)
     * to the surviving tag, so nothing is left on a dead tag. Published content that no longer satisfies the
     * tag rules is flagged "needs fixing" by the existing rule check.
     */
    @Transactional
    public ZitounaDtos.TagResponse mergeTags(ZitounaDtos.TagMergeRequest request) {
        ZitounaTag target = tagService.mergeTags(request.ids(), request.name(), request.typeId(), request.field());
        Set<Long> mergedAway = new HashSet<>(request.ids());
        mergedAway.remove(target.getId());
        replaceTag(mergedAway, target, false);
        markContentThatBreaksCurrentTagRules();
        return tagService.toResponse(target);
    }

    /** Swaps {@code fromIds} for {@code to} (or just removes them when null); a content item never gets a tag twice. */
    private void replaceTag(Set<Long> fromIds, ZitounaTag to, boolean queuedOnly) {
        for (ForumPost post : forumPostRepository.findAll()) {
            if (queuedOnly && !(needsReview(post.getModerationStatus()) || needsReview(post.getRevisionStatus()))) continue;
            if (swapTag(post.getTags(), fromIds, to)) {
                if (post.getHomeInstitution() != null && fromIds.contains(post.getHomeInstitution().getId())) post.setHomeInstitution(to);
                if (post.getPartnerInstitution() != null && fromIds.contains(post.getPartnerInstitution().getId())) post.setPartnerInstitution(to);
                forumPostRepository.save(post);
            }
        }
        for (Roadmap roadmap : roadmapRepository.findAll()) {
            if (queuedOnly && !needsReview(roadmap.getModerationStatus())) continue;
            if (swapTag(roadmap.getTags(), fromIds, to)) roadmapRepository.save(roadmap);
        }
        for (Resource material : resourceRepository.findAll()) {
            if (queuedOnly && !needsReview(material.getModerationStatus())) continue;
            if (swapTag(material.getTags(), fromIds, to)) resourceRepository.save(material);
        }
        if (!queuedOnly) {
            for (FaqEntry faq : faqEntryRepository.findAll()) {
                if (swapTag(faq.getTags(), fromIds, to)) faqEntryRepository.save(faq);
            }
        }
    }

    private boolean swapTag(Set<ZitounaTag> tags, Set<Long> fromIds, ZitounaTag to) {
        if (tags == null || tags.stream().noneMatch(tag -> fromIds.contains(tag.getId()))) return false;
        Set<ZitounaTag> next = new HashSet<>();
        tags.stream().filter(tag -> !fromIds.contains(tag.getId())).forEach(next::add);
        if (to != null) next.add(to);
        tags.clear();
        tags.addAll(next);
        return true;
    }

    @Transactional
    public void moderate(String area, Long id, ModerationStatus status, String note, Long expectedVersion) {
        if (status != ModerationStatus.APPROVED && status != ModerationStatus.REJECTED && status != ModerationStatus.NEEDS_FIXING) {
            throw new IllegalArgumentException("Unsupported moderation decision");
        }
        Set<ZitounaTag> entityTags = null;
        switch (area.toUpperCase(Locale.ROOT)) {
            case "FORUM" -> {
                ForumPost post = forumPostRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Forum post not found"));
                if (expectedVersion == null || expectedVersion != post.getVersion()) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Post changed; reload the moderation queue before reviewing it");
                }
                if (post.getRevisionStatus() != null) {
                    if (status == ModerationStatus.APPROVED) {
                        post.setTitle(post.getPendingTitle());
                        post.setContent(post.getPendingContent());
                        post.setPendingTitle(null);
                        post.setPendingContent(null);
                        post.setRevisionStatus(null);
                        post.setRevisionNote(null);
                    } else {
                        post.setRevisionStatus(status);
                        post.setRevisionNote(clean(note));
                    }
                } else {
                    post.setModerationStatus(status);
                    post.setModerationNote(clean(note));
                }
                forumPostRepository.save(post);
                entityTags = post.getTags();
            }
            case "ROADMAP" -> {
                Roadmap roadmap = roadmapRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Roadmap not found"));
                if (expectedVersion == null || expectedVersion != roadmap.getVersion()) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Roadmap changed; reload the moderation queue before reviewing it");
                }
                roadmap.setModerationStatus(status);
                roadmap.setModerationNote(clean(note));
                roadmapRepository.save(roadmap);
                entityTags = roadmap.getTags();
            }
            case "LEARNING_MATERIAL" -> {
                Resource resource = resourceRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
                resource.setModerationStatus(status);
                resource.setModerationNote(clean(note));
                resourceRepository.save(resource);
                entityTags = resource.getTags();
            }
            default -> throw new IllegalArgumentException("Unknown moderation area");
        }
        // Auto-approve any proposed tags when content is accepted
        if (status == ModerationStatus.APPROVED && entityTags != null) {
            // Rolls the whole decision back when the stored tags break the rules (e.g. after a tag was rejected)
            tagService.requireValidTagSet(entityTags);
            for (ZitounaTag tag : entityTags) {
                if (tag.getStatus() == TagStatus.PROPOSED) {
                    tag.setStatus(TagStatus.APPROVED);
                    zitounaTagRepository.save(tag);
                }
            }
        }
    }

    @Transactional
    public void setUserBanned(Long userId, boolean banned) {
        User user = userRepository.findById(userId).orElseThrow(() -> new EntityNotFoundException("User not found"));
        user.setBanned(banned);
        userRepository.save(user);
    }

    @Transactional
    public int markContentThatBreaksCurrentTagRules() {
        int changed = 0;
        for (ForumPost post : forumPostRepository.findAll()) {
            if (isPublished(post.getModerationStatus()) && !tagService.followsCurrentRules(post.getTags())) {
                post.setModerationStatus(ModerationStatus.NEEDS_FIXING);
                post.setModerationNote("Tag requirements changed; please update this contribution.");
                forumPostRepository.save(post);
                changed++;
            }
        }
        for (Roadmap roadmap : roadmapRepository.findAll()) {
            if (isPublished(roadmap.getModerationStatus()) && !tagService.followsCurrentRules(roadmap.getTags())) {
                roadmap.setModerationStatus(ModerationStatus.NEEDS_FIXING);
                roadmap.setModerationNote("Tag requirements changed; please update this contribution.");
                roadmapRepository.save(roadmap);
                changed++;
            }
        }
        for (Resource material : resourceRepository.findAll()) {
            if (isPublished(material.getModerationStatus()) && !tagService.followsCurrentRules(material.getTags())) {
                material.setModerationStatus(ModerationStatus.NEEDS_FIXING);
                material.setModerationNote("Tag requirements changed; please update this contribution.");
                resourceRepository.save(material);
                changed++;
            }
        }
        return changed;
    }

    private ZitounaDtos.LearningMaterialResponse materialResponse(Resource material) {
        return new ZitounaDtos.LearningMaterialResponse(
                material.getId(), material.getTitle(), material.getDescription(), material.getType(),
                material.getOriginalFilename(), material.getContentType(), material.getSizeBytes(),
                material.getGradeNote(), material.getSolutionApproach(), material.getMethodUsed(), material.getRoadmapFollowed(),
                userId(material.getAuthor()), username(material.getAuthor()), effectiveStatus(material.getModerationStatus()),
                material.getModerationNote(),
                tags(material.getTags()), thumbnailUrl(material),
                material.getCreatedAt(), material.getUpdatedAt());
    }

    /** Signed thumbnail link, only for signed-in callers (like every file link); anonymous visitors get a placeholder. */
    private String thumbnailUrl(Resource material) {
        if (material.getThumbnailFilename() == null || material.getScanStatus() != ScanStatus.CLEAN
                || CurrentUser.find().isEmpty()) {
            return null;
        }
        return fileUrlSigner.url(FileUrlSigner.THUMB, material.getId(), FileUrlSigner.INLINE, fileUrlSigner.expiryFromNow());
    }

    private ZitounaDtos.FaqResponse faqResponse(FaqEntry entry) {
        return new ZitounaDtos.FaqResponse(
                entry.getId(),
                entry.getQuestion(),
                entry.getAnswer(),
                entry.getPublished(),
                tags(entry.getTags()), // Fix: Converts Set<ZitounaTag> to List<TagResponse> using your existing tags() method
                entry.getCreatedAt(),
                entry.getUpdatedAt()
        );
    }

    private Map<String, Object> forumReviewDetails(ForumPost post) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", post.getVersion());
        details.put("tags", post.getTags().stream().map(ZitounaTag::getName).sorted().toList());
        if (post.getRevisionStatus() != null) {
            details.put("reviewKind", "Edited post awaiting approval");
            details.put("content", safe(post.getPendingContent()));
            details.put("publishedTitle", safe(post.getTitle()));
            details.put("publishedContent", safe(post.getContent()));
        } else {
            details.put("content", safe(post.getContent()));
        }
        details.put("reviewFiles", post.getAttachments().stream()
                .map(attachment -> reviewFile(attachment.getOriginalFilename(),
                        "/api/admin/previews/forum-files/" + attachment.getId(),
                        attachment.getMimeType(), attachment.getSizeBytes()))
                .toList());
        return details;
    }

    /** Files an administrator can download for review through the admin-only preview routes. */
    private Map<String, Object> reviewFile(String filename, String contentUrl, String mimeType, Long sizeBytes) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("filename", filename == null || filename.isBlank() ? "review-file" : filename);
        file.put("contentUrl", contentUrl);
        file.put("mimeType", safe(mimeType));
        file.put("sizeBytes", sizeBytes);
        return file;
    }

    private ZitounaDtos.ModerationQueueItem queueItem(String area, Long id, String title, User author,
                                                      ModerationStatus status, LocalDateTime submittedAt,
                                                      Map<String, Object> details, Set<ZitounaTag> tags) {
        Map<String, Object> withTags = new LinkedHashMap<>(details);
        withTags.put("tagItems", tags(tags));
        try {
            tagService.requireValidTagSet(tags);
        } catch (IllegalArgumentException problem) {
            withTags.put("tagProblem", problem.getMessage());
        }
        return new ZitounaDtos.ModerationQueueItem(area, id, title, userId(author), username(author),
                effectiveStatus(status), submittedAt, withTags);
    }

    private List<ZitounaDtos.TagResponse> tags(Set<ZitounaTag> tags) {
        if (tags == null) return List.of();
        // Content responses are public: never include internal tag moderation reasons.
        return tags.stream().sorted(Comparator.comparing(ZitounaTag::getName)).map(tagService::toPublicResponse).toList();
    }

    private boolean matchesTags(Set<ZitounaTag> tags, Set<Long> requested) {
        if (requested.isEmpty()) return true;
        if (tags == null) return false;
        Set<Long> actual = new HashSet<>();
        for (ZitounaTag tag : tags) {
            actual.add(tag.getId());
            ZitounaTag parent = tag.getParent();
            while (parent != null) {
                actual.add(parent.getId());
                parent = parent.getParent();
            }
        }
        return actual.containsAll(requested);
    }

    private boolean matchesQueueFilters(Set<ZitounaTag> tags, Set<Long> requestedTags, String query,
                                        String title, String body) {
        if (!matchesTags(tags, requestedTags)) return false;
        return query.isBlank() || contains(title, query) || contains(body, query)
                || tags(tags).stream().anyMatch(tag -> contains(tag.name(), query)
                || tag.aliases().stream().anyMatch(alias -> contains(alias, query)));
    }

    private boolean isPublished(ModerationStatus status) {
        return status == null || status == ModerationStatus.APPROVED;
    }

    private boolean needsReview(ModerationStatus status) {
        return status == ModerationStatus.PENDING || status == ModerationStatus.NEEDS_FIXING;
    }

    private ModerationStatus effectiveStatus(ModerationStatus status) {
        return status == null ? ModerationStatus.APPROVED : status;
    }

    private void requireActive(User user) {
        if (Boolean.TRUE.equals(user.getBanned()))
            throw new IllegalArgumentException("This account is not allowed to contribute");
    }

    private Long userId(User user) {
        return user == null ? null : user.getId();
    }

    private String username(User user) {
        return user == null ? null : user.getUsername();
    }

    private LocalDateTime latest(LocalDateTime updated, LocalDateTime created) {
        return updated == null ? created : updated;
    }

    private String excerpt(String value) {
        String clean = safe(value).strip().replaceAll("\\s+", " ");
        return clean.length() <= 260 ? clean : clean.substring(0, 257) + "...";
    }

    private String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }
}