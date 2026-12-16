package com.studywebsite.service;

import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.model.ResourceType;
import java.nio.file.Path;
import com.studywebsite.service.media.ThumbnailService;
import com.studywebsite.service.media.PdfArtifacts;
import com.studywebsite.security.CurrentUser;
import com.studywebsite.dto.FileAccessResponse;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.service.files.FileUrlSigner;
import com.studywebsite.service.media.FileScanner;
import com.studywebsite.service.media.FileRollback;
import java.time.Instant;
import com.studywebsite.security.AuthorVisibility;
import com.studywebsite.dto.ForumPostCreateDto;
import com.studywebsite.dto.RoadmapCreateDto;
import com.studywebsite.dto.zitouna.ZitounaDtos;
import com.studywebsite.service.roadmap.RoadmapLinkService;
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
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ZitounaService.class);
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
    private final com.studywebsite.service.roadmap.RoadmapRevisionService roadmapRevisions;
    private final com.studywebsite.service.media.ForumAttachmentService forumAttachments;
    private final com.studywebsite.service.roadmap.RoadmapVouchService roadmapVouches;
    private final RoadmapLinkService roadmapLinks;
    private final com.studywebsite.service.vote.VoteService votes;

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
                        userId(post.getAuthor()), username(post.getAuthor()), latest(post.publicUpdatedAt(), post.getCreatedAt()),
                        effectiveStatus(post.getModerationStatus()), tags(post.getTags())));

        Stream<ZitounaDtos.FeedItemResponse> roadmaps = roadmapRepository.findAll().stream()
                .filter(roadmap -> AuthorVisibility.isVisible(roadmap.getAuthor()))
                .filter(roadmap -> isPublished(roadmap.getModerationStatus()))
                .filter(roadmap -> matchesTags(roadmap.getTags(), requestedTags))
                .map(roadmap -> new ZitounaDtos.FeedItemResponse(
                        "ROADMAP", roadmap.getId(), roadmap.getTitle(), excerpt(roadmap.getDescription()),
                        userId(roadmap.getAuthor()), username(roadmap.getAuthor()), latest(roadmap.publicUpdatedAt(), roadmap.getCreatedAt()),
                        effectiveStatus(roadmap.getModerationStatus()), tags(roadmap.getTags())));

        Stream<ZitounaDtos.FeedItemResponse> materials = resourceRepository.findAll().stream()
                .filter(resource -> AuthorVisibility.isVisible(resource.getAuthor()))
                .filter(resource -> isPublished(resource.getModerationStatus()))
                .filter(resource -> matchesTags(resource.getTags(), requestedTags))
                .map(resource -> new ZitounaDtos.FeedItemResponse(
                        "LEARNING_MATERIAL", resource.getId(), resource.getTitle(), excerpt(resource.getDescription()),
                        userId(resource.getAuthor()), username(resource.getAuthor()), latest(resource.publicUpdatedAt(), resource.getCreatedAt()),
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
        String thumbnail = request.type() == ResourceType.PDF ? thumbnailService.generate(PdfArtifacts.document(Path.of(stored.path()))) : null;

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
                .institutionOrder(new ArrayList<>(selection.institutionOrder()))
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
                .sorted(Comparator.comparing(Resource::publicUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(material -> materialResponse(material, includePending && isOwner(material, userId)))
                .toList();
    }

    @Transactional
    public void deleteLearningMaterial(Long id) {
        Resource material = resourceRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        // Delete the stored files from disk, including a replacement still under review
        if (material.getPath() != null) {
            materialStorageService.delete(material.getPath());
        }
        thumbnailService.delete(material.getThumbnailFilename());
        if (material.getPendingPath() != null) {
            materialStorageService.delete(material.getPendingPath());
        }
        thumbnailService.delete(material.getPendingThumbnailFilename());
        votes.forget(com.studywebsite.model.VoteTarget.MATERIAL, List.of(id));
        resourceRepository.delete(material);
    }

    /**
     * The author's delete. A material that was never approved is deleted at once (files included); an approved one
     * stays public and a deletion request goes to the admin queue. Returns true when it was deleted.
     */
    @Transactional
    public boolean deleteOwnMaterial(Long id, AuthenticatedUserPrincipal principal) {
        Resource material = resourceRepository.findForModerationById(id)
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        if (!isOwner(material, principal.userId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author can delete this material");
        }
        if (!isPublished(material.getModerationStatus())) {
            deleteLearningMaterial(id);
            return true;
        }
        if (material.getRevisionStatus() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Withdraw your pending edit before asking to delete this material");
        }
        if (!material.isDeletionRequested()) {
            material.clearAuthorNotes();
            material.setDeletionRequestedAt(LocalDateTime.now());
            resourceRepository.save(material);
        }
        return false;
    }

    /** The author takes back a deletion request; the material stays as it is. */
    @Transactional
    public void withdrawMaterialDeletion(Long id, AuthenticatedUserPrincipal principal) {
        Resource material = resourceRepository.findForModerationById(id)
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        if (!isOwner(material, principal.userId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author can change this request");
        }
        material.setDeletionRequestedAt(null);
        resourceRepository.save(material);
    }

    /** One material for the viewer: published ones for everyone, unpublished only for their author or an admin. */
    @Transactional(readOnly = true)
    public ZitounaDtos.LearningMaterialResponse getMaterial(Long id, AuthenticatedUserPrincipal principal) {
        Resource material = requireMaterial(id, principal);
        return materialResponse(material, principal != null && isOwner(material, principal.userId()));
    }

    /** The owner's edit of a material's details; the file stays. */
    @Transactional
    public ZitounaDtos.LearningMaterialResponse editMaterial(Long id, ZitounaDtos.LearningMaterialRequest request,
                                                             AuthenticatedUserPrincipal principal) {
        return editMaterial(id, request, null, principal);
    }

    /**
     * The owner's edit of a material, optionally with a replacement {@code file}. An approved material stays public
     * as it is (file included) and the edit waits for review; an unpublished one is changed in place and goes back to
     * the queue.
     */
    @Transactional
    public ZitounaDtos.LearningMaterialResponse editMaterial(Long id, ZitounaDtos.LearningMaterialRequest request,
                                                             MultipartFile file, AuthenticatedUserPrincipal principal) {
        // Locked like a review decision, so an approval can't swap files while this edit stores a new one.
        Resource material = resourceRepository.findForModerationById(id)
                .orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        if (!principal.isAdmin() && !isOwner(material, principal.userId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author can change this material");
        }
        if (material.getModerationStatus() == ModerationStatus.REJECTED && material.getRevisionStatus() == null) {
            throw new IllegalArgumentException("Rejected materials cannot be edited");
        }
        if (material.isDeletionRequested()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Withdraw the deletion request before editing this material");
        }
        TagService.AppliedTags selected = tagService.resolveSelection(request.tags(), List.of(), userId(material.getAuthor()));
        boolean pending = material.getRevisionStatus() != null || isPublished(material.getModerationStatus());
        applyMaterialFields(material, request, selected, pending);
        if (file != null && !file.isEmpty()) {
            replaceMaterialFile(material, file, request.type(), pending);
        }
        if (pending) {
            if (material.getRevisionStatus() == null) {
                // Readers keep the published date; a new edit also replaces the note about a rejected one.
                if (material.getPublishedUpdatedAt() == null) material.setPublishedUpdatedAt(material.getUpdatedAt());
                material.clearAuthorNotes();
            }
            material.setRevisionSubmittedById(principal.userId());
            material.setRevisionStatus(ModerationStatus.PENDING);
            material.setRevisionNote(null);
        } else {
            material.setPublishedUpdatedAt(null);
            material.setModerationStatus(ModerationStatus.PENDING);
            material.setModerationNote(null);
        }
        return materialResponse(resourceRepository.save(material), true);
    }

    /**
     * Stores a replacement file through the same pipeline as a new upload (type, size and content checks, PDF re-render,
     * virus scan, thumbnail). With {@code pending} it waits beside the published file; otherwise it replaces it and the
     * old file is deleted once the edit is committed.
     */
    private void replaceMaterialFile(Resource material, MultipartFile file, ResourceType type, boolean pending) {
        LearningMaterialStorageService.StoredMaterial stored = materialStorageService.store(file, type);
        // Fail closed: an infected or unscannable upload aborts the transaction, which also deletes the stored file.
        fileScanner.requireClean(file);
        String thumbnail = type == ResourceType.PDF ? thumbnailService.generate(PdfArtifacts.document(Path.of(stored.path()))) : null;
        if (pending) {
            // A second replacement during the same review drops the first one.
            discardPendingFile(material);
            material.setPendingPath(stored.path());
            material.setPendingOriginalFilename(stored.originalFilename());
            material.setPendingContentType(stored.contentType());
            material.setPendingSizeBytes(stored.sizeBytes());
            material.setPendingType(type);
            material.setPendingThumbnailFilename(thumbnail);
            return;
        }
        deleteMaterialFilesAfterCommit(material.getPath(), material.getThumbnailFilename());
        material.setPath(stored.path());
        material.setOriginalFilename(stored.originalFilename());
        material.setContentType(stored.contentType());
        material.setSizeBytes(stored.sizeBytes());
        material.setType(type);
        material.setScanStatus(ScanStatus.CLEAN);
        material.setThumbnailFilename(thumbnail);
    }

    /** Deletes a replaced or discarded file only once the change is committed, so a rolled-back decision keeps it. */
    private void deleteMaterialFilesAfterCommit(String path, String thumbnail) {
        FileRollback.afterCommit(() -> {
            try {
                if (path != null) materialStorageService.delete(path);
            } catch (RuntimeException exception) {
                log.error("Unable to remove a replaced learning material file; storage reconciliation is required", exception);
            }
            thumbnailService.delete(thumbnail);
        });
    }

    /** Drops the replacement file of an edit under review (its files are deleted after commit). */
    private void discardPendingFile(Resource material) {
        if (!material.hasPendingFile()) return;
        deleteMaterialFilesAfterCommit(material.getPendingPath(), material.getPendingThumbnailFilename());
        clearPendingFileFields(material);
    }

    private static void clearPendingFileFields(Resource material) {
        material.setPendingPath(null);
        material.setPendingOriginalFilename(null);
        material.setPendingContentType(null);
        material.setPendingSizeBytes(null);
        material.setPendingType(null);
        material.setPendingThumbnailFilename(null);
    }

    private boolean isOwner(Resource material, Long userId) {
        return userId != null && material.getAuthor() != null && Objects.equals(material.getAuthor().getId(), userId);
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
        if (material.hasPendingFile() && principal != null && isOwner(material, principal.userId())) {
            // The author's own view shows their edit, so its replacement file: inline only, like any unpublished file.
            return new FileAccessResponse(fileUrlSigner.url(FileUrlSigner.MATERIAL_PENDING, id, FileUrlSigner.INLINE, expires), null, expires);
        }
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
                .filter(post -> matchesQueueFilters(post.reviewTags(), requestedTags, cleanQuery,
                        post.getRevisionStatus() == null ? post.getTitle() : post.getPendingTitle(),
                        post.getRevisionStatus() == null ? post.getContent() : post.getPendingContent()))
                .map(post -> queueItem("FORUM", post.getId(),
                        post.getRevisionStatus() == null ? post.getTitle() : post.getPendingTitle(), post.getAuthor(),
                        post.getRevisionStatus() == null ? post.getModerationStatus() : post.getRevisionStatus(),
                        post.getUpdatedAt(), forumReviewDetails(post), post.reviewTags(), post.reviewInstitutionOrder()));
        // A pending revision is reviewed (and searched) by its own text and tags, not the published ones.
        Stream<ZitounaDtos.ModerationQueueItem> roadmaps = roadmapRepository.findAll().stream()
                .filter(roadmap -> needsReview(roadmap.getModerationStatus()) || needsReview(roadmap.getRevisionStatus()))
                .filter(roadmap -> matchesQueueFilters(roadmap.reviewTags(), requestedTags, cleanQuery,
                        roadmapReviewTitle(roadmap), roadmapReviewDescription(roadmap)))
                .map(roadmap -> queueItem("ROADMAP", roadmap.getId(), roadmapReviewTitle(roadmap), roadmap.getAuthor(),
                        roadmap.getRevisionStatus() == null ? roadmap.getModerationStatus() : roadmap.getRevisionStatus(),
                        roadmap.getRevisionStatus() == null ? roadmap.getCreatedAt() : roadmap.getUpdatedAt(),
                        roadmapReviewDetails(roadmap), roadmap.reviewTags(), roadmap.reviewInstitutionOrder()));
        Stream<ZitounaDtos.ModerationQueueItem> materials = resourceRepository.findAll().stream()
                .filter(material -> needsReview(material.getModerationStatus()) || needsReview(material.getRevisionStatus())
                        || material.isDeletionRequested())
                .filter(material -> matchesQueueFilters(material.reviewTags(), requestedTags, cleanQuery,
                        materialView(material, true).title(), materialView(material, true).description()))
                .map(material -> queueItem("LEARNING_MATERIAL", material.getId(), materialView(material, true).title(),
                        material.getAuthor(),
                        material.isDeletionRequested() ? ModerationStatus.PENDING
                                : material.getRevisionStatus() == null ? material.getModerationStatus() : material.getRevisionStatus(),
                        material.isDeletionRequested() ? material.getDeletionRequestedAt()
                                : material.getRevisionStatus() == null ? material.getCreatedAt() : material.getUpdatedAt(),
                        materialReviewDetails(material), material.reviewTags(), material.reviewInstitutionOrder()));
        // A vouch is reviewed on its own, independent of any edit of its roadmap; it shows the roadmap's tags.
        Stream<ZitounaDtos.ModerationQueueItem> vouches = roadmapVouches.pending().stream()
                .filter(vouch -> matchesQueueFilters(vouch.getNode().getRoadmap().getTags(), requestedTags, cleanQuery,
                        roadmapVouches.reviewTitle(vouch),
                        safe(vouch.getNote()) + " " + safe(vouch.getNode().getRoadmap().getTitle())))
                .map(vouch -> {
                    Map<String, Object> details = roadmapVouches.reviewDetails(vouch);
                    details.put("tags", vouch.getNode().getRoadmap().getTags().stream().map(ZitounaTag::getName).sorted().toList());
                    return new ZitounaDtos.ModerationQueueItem("VOUCH", vouch.getId(), roadmapVouches.reviewTitle(vouch),
                            userId(vouch.getVoucher()), username(vouch.getVoucher()), ModerationStatus.PENDING,
                            vouch.getCreatedAt(), details);
                });
        return Stream.of(forum, roadmaps, materials, vouches).flatMap(stream -> stream)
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
        if (content.isBlank() && post.getAttachments().stream().allMatch(com.studywebsite.model.ForumAttachment::isPendingRemove)) {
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
        if (post.getRevisionStatus() != null) {
            post.getPendingTags().clear();
            post.getPendingTags().addAll(selected.tags());
            replaceOrder(post.getPendingInstitutionOrder(), selected.institutionOrder());
            post.setPendingHomeInstitution(selected.homeInstitution());
            post.setPendingPartnerInstitution(selected.partnerInstitution());
            post.setPendingTagsSet(true);
        } else {
            post.setTags(selected.tags());
            replaceOrder(post.getInstitutionOrder(), selected.institutionOrder());
            post.setHomeInstitution(selected.homeInstitution());
            post.setPartnerInstitution(selected.partnerInstitution());
        }
        forumPostRepository.save(post);
    }

    @Transactional
    public void editQueuedRoadmap(Long id, RoadmapCreateDto dto) {
        Roadmap roadmap = roadmapRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Roadmap not found"));
        requireQueued(needsReview(roadmap.getModerationStatus()) || needsReview(roadmap.getRevisionStatus()));
        TagService.AppliedTags selected = tagService.resolveSelection(dto.getTagSelection(), List.of(), userId(roadmap.getAuthor()));
        if (roadmap.getRevisionStatus() != null) {
            roadmap.setPendingTitle(dto.getTitle().strip());
            roadmap.setPendingDescription(dto.getDescription());
            roadmap.getPendingTags().clear();
            roadmap.getPendingTags().addAll(selected.tags());
            replaceOrder(roadmap.getPendingInstitutionOrder(), selected.institutionOrder());
        } else {
            roadmap.setTitle(dto.getTitle().strip());
            roadmap.setDescription(dto.getDescription());
            roadmap.setTags(selected.tags());
            replaceOrder(roadmap.getInstitutionOrder(), selected.institutionOrder());
        }
        roadmapRepository.save(roadmap);
    }

    /** The uploaded file (and therefore the type) cannot be replaced here. */
    @Transactional
    public void editQueuedMaterial(Long id, ZitounaDtos.LearningMaterialRequest request) {
        Resource material = resourceRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
        requireQueued(needsReview(material.getModerationStatus()) || needsReview(material.getRevisionStatus()));
        TagService.AppliedTags selected = tagService.resolveSelection(request.tags(), List.of(), userId(material.getAuthor()));
        applyMaterialFields(material, request, selected, material.getRevisionStatus() != null);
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

    /** How many published contributions would stop following the tag rules (and need fixing) after this edit. */
    @Transactional(readOnly = true)
    public ZitounaDtos.TagEditImpactResponse tagEditImpact(Long id, String name, Long typeId) {
        TagService.TagEdit edit = tagService.checkTagEdit(id, name, typeId);
        int affected = 0;
        for (ForumPost post : forumPostRepository.findAll()) {
            if (breaksAfter(post.getModerationStatus(), post.getTags(), edit)) affected++;
        }
        for (Roadmap roadmap : roadmapRepository.findAll()) {
            if (breaksAfter(roadmap.getModerationStatus(), roadmap.getTags(), edit)) affected++;
        }
        for (Resource material : resourceRepository.findAll()) {
            if (breaksAfter(material.getModerationStatus(), material.getTags(), edit)) affected++;
        }
        return new ZitounaDtos.TagEditImpactResponse(affected);
    }

    private boolean breaksAfter(ModerationStatus status, Set<ZitounaTag> tags, TagService.TagEdit edit) {
        if (!isPublished(status) || tags == null || tags.stream().noneMatch(tag -> tag.getId().equals(edit.tag().getId()))) {
            return false;
        }
        return tagService.followsCurrentRules(tags) && !tagService.followsRulesAfter(tags, edit);
    }

    /**
     * Renames a tag and/or changes its type (the field follows the type). An institution that moves to another
     * field leaves every saved institution order; published content that breaks the rules then needs fixing.
     */
    @Transactional
    public ZitounaDtos.TagUpdateResponse updateTag(Long id, ZitounaDtos.TagUpdateRequest request) {
        TagService.TagEdit edit = tagService.checkTagEdit(id, request.name(), request.typeId());
        boolean leavesInstitutions = edit.leavesField(TagField.INSTITUTION);
        ZitounaTag tag = tagService.applyTagEdit(edit);
        if (leavesInstitutions) removeFromInstitutionOrders(tag.getId());
        int needsFixing = markContentThatBreaksCurrentTagRules();
        return new ZitounaDtos.TagUpdateResponse(tagService.toResponse(tag), needsFixing);
    }

    /** Takes a tag out of every institution order (published and pending); the institutions after it move up. */
    private void removeFromInstitutionOrders(Long tagId) {
        for (ForumPost post : forumPostRepository.findAll()) {
            // Non-short-circuit: both orders lose the tag
            boolean changed = removeFromOrder(post.getInstitutionOrder(), tagId) | removeFromOrder(post.getPendingInstitutionOrder(), tagId)
                    | isTag(post.getHomeInstitution(), tagId) | isTag(post.getPartnerInstitution(), tagId)
                    | isTag(post.getPendingHomeInstitution(), tagId) | isTag(post.getPendingPartnerInstitution(), tagId);
            if (!changed) continue;
            // Home and partner are the first two of the order (posts saved before the order existed only have these two)
            List<ZitounaTag> published = firstTwo(post.getInstitutionOrder(), tagId, post.getHomeInstitution(), post.getPartnerInstitution());
            post.setHomeInstitution(published.isEmpty() ? null : published.get(0));
            post.setPartnerInstitution(published.size() < 2 ? null : published.get(1));
            List<ZitounaTag> pending = firstTwo(post.getPendingInstitutionOrder(), tagId, post.getPendingHomeInstitution(), post.getPendingPartnerInstitution());
            post.setPendingHomeInstitution(pending.isEmpty() ? null : pending.get(0));
            post.setPendingPartnerInstitution(pending.size() < 2 ? null : pending.get(1));
            forumPostRepository.save(post);
        }
        for (Roadmap roadmap : roadmapRepository.findAll()) {
            boolean published = removeFromOrder(roadmap.getInstitutionOrder(), tagId);
            boolean pending = removeFromOrder(roadmap.getPendingInstitutionOrder(), tagId);
            if (published || pending) roadmapRepository.save(roadmap);
        }
        for (Resource material : resourceRepository.findAll()) {
            boolean published = removeFromOrder(material.getInstitutionOrder(), tagId);
            boolean pending = removeFromOrder(material.getPendingInstitutionOrder(), tagId);
            if (published || pending) resourceRepository.save(material);
        }
    }

    private static boolean removeFromOrder(List<ZitounaTag> order, Long tagId) {
        return order != null && order.removeIf(tag -> isTag(tag, tagId));
    }

    private static boolean isTag(ZitounaTag tag, Long tagId) {
        return tag != null && tagId.equals(tag.getId());
    }

    private static List<ZitounaTag> firstTwo(List<ZitounaTag> order, Long tagId, ZitounaTag home, ZitounaTag partner) {
        List<ZitounaTag> source = order != null && !order.isEmpty() ? order : Arrays.asList(home, partner);
        return source.stream().filter(tag -> tag != null && !isTag(tag, tagId)).limit(2).toList();
    }

    /** Swaps {@code fromIds} for {@code to} (or just removes them when null); a content item never gets a tag twice. */
    private void replaceTag(Set<Long> fromIds, ZitounaTag to, boolean queuedOnly) {
        for (ForumPost post : forumPostRepository.findAll()) {
            boolean changed = false;
            if ((!queuedOnly || needsReview(post.getModerationStatus())) && swapTag(post.getTags(), fromIds, to)) {
                if (post.getHomeInstitution() != null && fromIds.contains(post.getHomeInstitution().getId())) post.setHomeInstitution(to);
                if (post.getPartnerInstitution() != null && fromIds.contains(post.getPartnerInstitution().getId())) post.setPartnerInstitution(to);
                swapInOrder(post.getInstitutionOrder(), fromIds, to);
                changed = true;
            }
            if ((!queuedOnly || needsReview(post.getRevisionStatus())) && swapTag(post.getPendingTags(), fromIds, to)) {
                if (post.getPendingHomeInstitution() != null && fromIds.contains(post.getPendingHomeInstitution().getId())) post.setPendingHomeInstitution(to);
                if (post.getPendingPartnerInstitution() != null && fromIds.contains(post.getPendingPartnerInstitution().getId())) post.setPendingPartnerInstitution(to);
                swapInOrder(post.getPendingInstitutionOrder(), fromIds, to);
                changed = true;
            }
            if (changed) forumPostRepository.save(post);
        }
        for (Roadmap roadmap : roadmapRepository.findAll()) {
            boolean published = (!queuedOnly || needsReview(roadmap.getModerationStatus())) && swapTag(roadmap.getTags(), fromIds, to);
            boolean pending = (!queuedOnly || needsReview(roadmap.getRevisionStatus())) && swapTag(roadmap.getPendingTags(), fromIds, to);
            if (published) swapInOrder(roadmap.getInstitutionOrder(), fromIds, to);
            if (pending) swapInOrder(roadmap.getPendingInstitutionOrder(), fromIds, to);
            if (published || pending) roadmapRepository.save(roadmap);
        }
        for (Resource material : resourceRepository.findAll()) {
            boolean published = (!queuedOnly || needsReview(material.getModerationStatus())) && swapTag(material.getTags(), fromIds, to);
            boolean pending = (!queuedOnly || needsReview(material.getRevisionStatus())) && swapTag(material.getPendingTags(), fromIds, to);
            if (published) swapInOrder(material.getInstitutionOrder(), fromIds, to);
            if (pending) swapInOrder(material.getPendingInstitutionOrder(), fromIds, to);
            if (published || pending) resourceRepository.save(material);
        }
        if (!queuedOnly) {
            for (FaqEntry faq : faqEntryRepository.findAll()) {
                if (swapTag(faq.getTags(), fromIds, to)) faqEntryRepository.save(faq);
            }
        }
    }

    /** Like {@link #swapTag} for an ordered institution list: {@code to} takes the first replaced position. */
    private void swapInOrder(List<ZitounaTag> order, Set<Long> fromIds, ZitounaTag to) {
        if (order == null || order.stream().noneMatch(tag -> fromIds.contains(tag.getId()))) return;
        List<ZitounaTag> next = new ArrayList<>();
        for (ZitounaTag tag : order) {
            ZitounaTag kept = fromIds.contains(tag.getId()) ? to : tag;
            if (kept != null && !next.contains(kept)) next.add(kept);
        }
        replaceOrder(order, next);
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

    private void requireIndependentReview(AuthenticatedUserPrincipal actor, User author, Long revisionSubmitter,
                                          ModerationStatus current, ModerationStatus revision, ModerationStatus decision) {
        Long owner = userId(author);
        Long submitter = revision != null && revisionSubmitter != null ? revisionSubmitter : owner;
        if (decision == ModerationStatus.WITHDRAWN) {
            if (!actor.userId().equals(submitter)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the submitter can withdraw this submission");
            }
            if (!needsReview(revision != null ? revision : current)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This submission is no longer awaiting review");
            }
        } else {
            if (actor.userId().equals(owner) || actor.userId().equals(submitter)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Another administrator must review your submission");
            }
            if (revision == null && (current == ModerationStatus.WITHDRAWN || isPublished(current))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This submission is no longer awaiting review");
            }
        }
    }

    @Transactional
    public void moderate(AuthenticatedUserPrincipal actor, String area, Long id, ModerationStatus status,
                         String note, Long expectedVersion) {
        if (actor == null || !actor.isAdmin() || actor.userId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access required");
        }
        if (status == null || status == ModerationStatus.PENDING) {
            throw new IllegalArgumentException("Unsupported moderation decision");
        }
        boolean withdrawing = status == ModerationStatus.WITHDRAWN;
        Set<ZitounaTag> entityTags = null;
        switch (area.toUpperCase(Locale.ROOT)) {
            case "VOUCH" -> {
                roadmapVouches.decide(actor, id, status, note, expectedVersion);
                return;
            }
            case "FORUM" -> {
                ForumPost post = forumPostRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Forum post not found"));
                requireIndependentReview(actor, post.getAuthor(), post.getRevisionSubmittedById(),
                        post.getModerationStatus(), post.getRevisionStatus(), status);
                if (expectedVersion == null || expectedVersion != post.getVersion()) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Post changed; reload the moderation queue before reviewing it");
                }
                if (post.getRevisionStatus() != null) {
                    if (withdrawing) {
                        discardForumRevision(post);
                    } else if (status == ModerationStatus.APPROVED) {
                        forumAttachments.publishPending(post);
                        post.setTitle(post.getPendingTitle());
                        post.setContent(post.getPendingContent());
                        if (post.hasRevisionTags()) {
                            post.getTags().clear();
                            post.getTags().addAll(post.getPendingTags());
                            replaceOrder(post.getInstitutionOrder(), post.getPendingInstitutionOrder());
                            post.setHomeInstitution(post.getPendingHomeInstitution());
                            post.setPartnerInstitution(post.getPendingPartnerInstitution());
                        }
                        if (post.hasRevisionLinks()) {
                            post.getLinks().clear();
                            post.getLinks().addAll(post.getPendingLinks().stream().map(RoadmapNodeLink::copy).toList());
                        }
                        post.getPendingLinks().clear();
                        post.setPendingLinksSet(null);
                        post.getPendingTags().clear();
                        post.getPendingInstitutionOrder().clear();
                        post.setPendingHomeInstitution(null);
                        post.setPendingPartnerInstitution(null);
                        post.setPendingTagsSet(null);
                        post.setModerationStatus(ModerationStatus.APPROVED);
                        post.setModerationNote(null);
                        if (post.getPendingEditedAt() != null) post.setEditedAt(post.getPendingEditedAt());
                        post.setPendingEditedAt(null);
                        post.setPublishedUpdatedAt(LocalDateTime.now());
                        post.setEditRejectedAt(null);
                        post.setEditRejectionNote(null);
                        post.setPendingTitle(null);
                        post.setPendingContent(null);
                        post.setRevisionStatus(null);
                        post.setRevisionSubmittedById(null);
                        post.setRevisionNote(null);
                    } else if (status == ModerationStatus.REJECTED) {
                        // A rejected edit is discarded: the author sees the published post again.
                        discardForumRevision(post);
                        post.setEditRejectedAt(LocalDateTime.now());
                        post.setEditRejectionNote(clean(note));
                    } else {
                        post.setRevisionStatus(status);
                        post.setRevisionNote(clean(note));
                    }
                } else {
                    post.setModerationStatus(status);
                    post.setModerationNote(withdrawing ? null : clean(note));
                }
                if (status == ModerationStatus.APPROVED) post.setApprovalNote(clean(note));
                forumPostRepository.save(post);
                entityTags = post.getTags();
            }
            case "ROADMAP" -> {
                Roadmap roadmap = roadmapRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Roadmap not found"));
                requireIndependentReview(actor, roadmap.getAuthor(), roadmap.getRevisionSubmittedById(),
                        roadmap.getModerationStatus(), roadmap.getRevisionStatus(), status);
                if (expectedVersion == null || expectedVersion != roadmap.getVersion()) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Roadmap changed; reload the moderation queue before reviewing it");
                }
                if (roadmap.getRevisionStatus() != null) {
                    if (withdrawing) {
                        roadmapRevisions.clear(roadmap);
                    } else if (status == ModerationStatus.APPROVED) {
                        roadmapRevisions.publish(roadmap);
                        roadmap.setModerationStatus(ModerationStatus.APPROVED);
                        roadmap.setModerationNote(null);
                    } else if (status == ModerationStatus.REJECTED) {
                        // A rejected edit is discarded: the author sees the published roadmap again.
                        roadmapRevisions.clear(roadmap);
                        roadmap.setEditRejectedAt(LocalDateTime.now());
                        roadmap.setEditRejectionNote(clean(note));
                    } else {
                        roadmap.setRevisionStatus(status);
                        roadmap.setRevisionNote(clean(note));
                    }
                } else {
                    roadmap.setModerationStatus(status);
                    roadmap.setModerationNote(withdrawing ? null : clean(note));
                }
                if (status == ModerationStatus.APPROVED) roadmap.setApprovalNote(clean(note));
                roadmapRepository.save(roadmap);
                entityTags = roadmap.getTags();
            }
            case "LEARNING_MATERIAL" -> {
                Resource resource = resourceRepository.findForModerationById(id).orElseThrow(() -> new EntityNotFoundException("Learning material not found"));
                if (resource.isDeletionRequested()) {
                    // The author asked to delete an approved material: accepting deletes it, anything else keeps it.
                    requireIndependentReview(actor, resource.getAuthor(), userId(resource.getAuthor()),
                            ModerationStatus.APPROVED, ModerationStatus.PENDING, status);
                    if (status == ModerationStatus.NEEDS_FIXING) {
                        throw new IllegalArgumentException("A deletion request can only be accepted or rejected");
                    }
                    if (status == ModerationStatus.APPROVED) {
                        deleteLearningMaterial(id);
                    } else {
                        resource.setDeletionRequestedAt(null);
                        if (!withdrawing) {
                            resource.clearAuthorNotes();
                            resource.setDeletionRejectedAt(LocalDateTime.now());
                            resource.setDeletionRejectionNote(clean(note));
                        }
                        resourceRepository.save(resource);
                    }
                    return;
                }
                requireIndependentReview(actor, resource.getAuthor(), resource.getRevisionSubmittedById(),
                        resource.getModerationStatus(), resource.getRevisionStatus(), status);
                if (resource.getRevisionStatus() != null) {
                    if (withdrawing) {
                        clearMaterialRevision(resource);
                    } else if (status == ModerationStatus.APPROVED) {
                        publishMaterialRevision(resource);
                    } else if (status == ModerationStatus.REJECTED) {
                        // A rejected edit is discarded: the author sees the published material again.
                        clearMaterialRevision(resource);
                        resource.clearAuthorNotes();
                        resource.setEditRejectedAt(LocalDateTime.now());
                        resource.setEditRejectionNote(clean(note));
                    } else {
                        resource.setRevisionStatus(status);
                        resource.setRevisionNote(clean(note));
                    }
                } else {
                    resource.setModerationStatus(status);
                    resource.setModerationNote(withdrawing ? null : clean(note));
                }
                if (status == ModerationStatus.APPROVED) resource.setApprovalNote(clean(note));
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
        return materialResponse(material, false);
    }

    /** With {@code includeRevision} (the owner's own view), a pending edit is shown instead of the published fields. */
    private ZitounaDtos.LearningMaterialResponse materialResponse(Resource material, boolean includeRevision) {
        MaterialFields shown = materialView(material, includeRevision);
        // The owner's view of an edit that replaces the file shows the new file.
        boolean newFile = includeRevision && material.hasPendingFile();
        return new ZitounaDtos.LearningMaterialResponse(
                material.getId(), shown.title(), shown.description(),
                newFile ? material.getPendingType() : material.getType(),
                newFile ? material.getPendingOriginalFilename() : material.getOriginalFilename(),
                newFile ? material.getPendingContentType() : material.getContentType(),
                newFile ? material.getPendingSizeBytes() : material.getSizeBytes(),
                shown.gradeNote(), shown.solutionApproach(), shown.methodUsed(), shown.roadmapFollowed(),
                userId(material.getAuthor()), username(material.getAuthor()), effectiveStatus(shown.status()),
                shown.note(),
                tags(shown.tags()), orderIds(shown.institutionOrder()), newFile ? pendingThumbnailUrl(material) : thumbnailUrl(material),
                material.getCreatedAt(),
                includeRevision && material.getRevisionStatus() != null ? material.getUpdatedAt() : material.publicUpdatedAt(),
                includeRevision && material.getRevisionStatus() != null,
                includeRevision ? material.getEditRejectedAt() : null,
                includeRevision ? material.getEditRejectionNote() : null,
                newFile, includeRevision && material.isDeletionRequested(),
                includeRevision ? material.getApprovalNote() : null,
                includeRevision ? material.getDeletionRejectedAt() : null,
                includeRevision ? material.getDeletionRejectionNote() : null,
                null, false);
    }

    private record MaterialFields(String title, String description, String gradeNote, String solutionApproach,
                                  String methodUsed, String roadmapFollowed, Set<ZitounaTag> tags,
                                  List<ZitounaTag> institutionOrder, ModerationStatus status, String note) {
    }

    /** The fields under review (the pending revision, if any and wanted) or the published ones. */
    private MaterialFields materialView(Resource m, boolean includeRevision) {
        if (includeRevision && m.getRevisionStatus() != null) {
            return new MaterialFields(m.getPendingTitle(), m.getPendingDescription(), m.getPendingGradeNote(),
                    m.getPendingSolutionApproach(), m.getPendingMethodUsed(), m.getPendingRoadmapFollowed(),
                    m.getPendingTags(), m.getPendingInstitutionOrder(), m.getRevisionStatus(), m.getRevisionNote());
        }
        return new MaterialFields(m.getTitle(), m.getDescription(), m.getGradeNote(), m.getSolutionApproach(),
                m.getMethodUsed(), m.getRoadmapFollowed(), m.getTags(), m.getInstitutionOrder(),
                m.getModerationStatus(), m.getModerationNote());
    }

    /** Writes an edit into the pending revision ({@code pending}) or straight into the material. The file never changes. */
    private void applyMaterialFields(Resource m, ZitounaDtos.LearningMaterialRequest request, TagService.AppliedTags selected,
                                     boolean pending) {
        Set<ZitounaTag> tags = selected.tags();
        if (pending) {
            m.setPendingTitle(request.title().trim());
            m.setPendingDescription(clean(request.description()));
            m.setPendingGradeNote(clean(request.gradeNote()));
            m.setPendingSolutionApproach(clean(request.solutionApproach()));
            m.setPendingMethodUsed(clean(request.methodUsed()));
            m.setPendingRoadmapFollowed(clean(request.roadmapFollowed()));
            m.getPendingTags().clear();
            m.getPendingTags().addAll(tags);
            replaceOrder(m.getPendingInstitutionOrder(), selected.institutionOrder());
        } else {
            m.setTitle(request.title().trim());
            m.setDescription(clean(request.description()));
            m.setGradeNote(clean(request.gradeNote()));
            m.setSolutionApproach(clean(request.solutionApproach()));
            m.setMethodUsed(clean(request.methodUsed()));
            m.setRoadmapFollowed(clean(request.roadmapFollowed()));
            m.setTags(tags);
            replaceOrder(m.getInstitutionOrder(), selected.institutionOrder());
        }
    }

    /** Replaces an ordered institution list in place (keeps Hibernate's collection). */
    private static void replaceOrder(List<ZitounaTag> target, List<ZitounaTag> source) {
        target.clear();
        target.addAll(source);
    }

    /** The ids of the ordered institutions, for edit forms to restore the order. */
    static List<Long> orderIds(List<ZitounaTag> order) {
        return order == null ? List.of() : order.stream().map(ZitounaTag::getId).toList();
    }

    /** Approval of an owner's edit: the revision replaces the published fields. */
    private void publishMaterialRevision(Resource m) {
        if (m.hasPendingFile()) {
            // The new file goes public; the old one is deleted once the approval is committed.
            deleteMaterialFilesAfterCommit(m.getPath(), m.getThumbnailFilename());
            m.setPath(m.getPendingPath());
            m.setOriginalFilename(m.getPendingOriginalFilename());
            m.setContentType(m.getPendingContentType());
            m.setSizeBytes(m.getPendingSizeBytes());
            m.setType(m.getPendingType());
            m.setThumbnailFilename(m.getPendingThumbnailFilename());
            m.setScanStatus(ScanStatus.CLEAN);
            clearPendingFileFields(m);
        }
        m.setTitle(m.getPendingTitle());
        m.setDescription(m.getPendingDescription());
        m.setGradeNote(m.getPendingGradeNote());
        m.setSolutionApproach(m.getPendingSolutionApproach());
        m.setMethodUsed(m.getPendingMethodUsed());
        m.setRoadmapFollowed(m.getPendingRoadmapFollowed());
        m.getTags().clear();
        m.getTags().addAll(m.getPendingTags());
        replaceOrder(m.getInstitutionOrder(), m.getPendingInstitutionOrder());
        m.setModerationStatus(ModerationStatus.APPROVED);
        m.setModerationNote(null);
        m.setPublishedUpdatedAt(LocalDateTime.now());
        m.setEditRejectedAt(null);
        m.setEditRejectionNote(null);
        clearMaterialRevision(m);
    }

    /** Drops an owner's edit; the published fields and file stay as they are. */
    private void clearMaterialRevision(Resource m) {
        discardPendingFile(m);
        m.setPendingTitle(null);
        m.setPendingDescription(null);
        m.setPendingGradeNote(null);
        m.setPendingSolutionApproach(null);
        m.setPendingMethodUsed(null);
        m.setPendingRoadmapFollowed(null);
        m.getPendingTags().clear();
        m.getPendingInstitutionOrder().clear();
        m.setRevisionStatus(null);
        m.setRevisionSubmittedById(null);
        m.setRevisionNote(null);
    }

    private Map<String, Object> materialReviewDetails(Resource material) {
        MaterialFields shown = materialView(material, true);
        Map<String, Object> details = new LinkedHashMap<>();
        if (material.isDeletionRequested()) {
            details.put("deletionRequest", true);
            details.put("revisionSubmittedById", userId(material.getAuthor()));
        }
        if (material.getRevisionStatus() != null) {
            details.put("revisionSubmittedById", material.getRevisionSubmittedById());
            details.put("reviewKind", "Edited material awaiting approval");
            details.put("publishedTitle", safe(material.getTitle()));
            details.put("publishedDescription", safe(material.getDescription()));
            details.put("publishedTags", material.getTags().stream().map(ZitounaTag::getName).sorted().toList());
            // The rest of the published fields, so the review page can show what the edit changes.
            details.put("publishedGrade", safe(material.getGradeNote()));
            details.put("publishedSolutionApproach", safe(material.getSolutionApproach()));
            details.put("publishedMethod", safe(material.getMethodUsed()));
            details.put("publishedRoadmap", safe(material.getRoadmapFollowed()));
            if (material.hasPendingFile()) {
                details.put("publishedFilename", safe(material.getOriginalFilename()));
                details.put("publishedType", material.getType().name());
            }
        }
        boolean newFile = material.getRevisionStatus() != null && material.hasPendingFile();
        details.put("description", safe(shown.description()));
        details.put("type", (newFile ? material.getPendingType() : material.getType()).name());
        details.put("tags", shown.tags().stream().map(ZitounaTag::getName).sorted().toList());
        details.put("grade", safe(shown.gradeNote()));
        details.put("solutionApproach", safe(shown.solutionApproach()));
        details.put("method", safe(shown.methodUsed()));
        details.put("roadmap", safe(shown.roadmapFollowed()));
        details.put("filename", safe(newFile ? material.getPendingOriginalFilename() : material.getOriginalFilename()));
        Map<String, Object> published = reviewFile(material.getOriginalFilename(),
                "/api/admin/previews/material-files/" + material.getId(),
                material.getContentType(), material.getSizeBytes(), material.getPath());
        if (newFile) {
            // The replacement first, so the review page opens it.
            Map<String, Object> replacement = reviewFile(material.getPendingOriginalFilename(),
                    "/api/admin/previews/material-files/" + material.getId() + "/pending",
                    material.getPendingContentType(), material.getPendingSizeBytes(), material.getPendingPath());
            replacement.put("change", "added");
            published.put("change", "replaced");
            details.put("reviewFiles", List.of(replacement, published));
        } else {
            details.put("reviewFiles", List.of(published));
        }
        return details;
    }

    private String roadmapReviewTitle(Roadmap roadmap) {
        return roadmap.getRevisionStatus() == null ? roadmap.getTitle() : roadmap.getPendingTitle();
    }

    private String roadmapReviewDescription(Roadmap roadmap) {
        return roadmap.getRevisionStatus() == null ? roadmap.getDescription() : roadmap.getPendingDescription();
    }

    private Map<String, Object> roadmapReviewDetails(Roadmap roadmap) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", roadmap.getVersion());
        if (roadmap.getRevisionStatus() != null) {
            details.put("revisionSubmittedById", roadmap.getRevisionSubmittedById());
            details.put("reviewKind", "Edited roadmap awaiting approval");
            details.put("publishedTitle", safe(roadmap.getTitle()));
            details.put("publishedDescription", safe(roadmap.getDescription()));
            details.put("publishedTags", roadmap.getTags().stream().map(ZitounaTag::getName).sorted().toList());
            details.put("graphDiff", roadmapRevisions.diff(roadmap));
        }
        details.put("description", safe(roadmapReviewDescription(roadmap)));
        details.put("tags", roadmap.reviewTags().stream().map(ZitounaTag::getName).sorted().toList());
        return details;
    }

    /** Signed thumbnail link, only for signed-in callers (like every file link); anonymous visitors get a placeholder. */
    private String thumbnailUrl(Resource material) {
        if (material.getThumbnailFilename() == null || material.getScanStatus() != ScanStatus.CLEAN
                || CurrentUser.find().isEmpty()) {
            return null;
        }
        return fileUrlSigner.url(FileUrlSigner.THUMB, material.getId(), FileUrlSigner.INLINE, fileUrlSigner.expiryFromNow());
    }

    /** Signed link to the thumbnail of a replacement file; only the owner's own view asks for it. */
    private String pendingThumbnailUrl(Resource material) {
        if (material.getPendingThumbnailFilename() == null || CurrentUser.find().isEmpty()) return null;
        return fileUrlSigner.url(FileUrlSigner.THUMB_PENDING, material.getId(), FileUrlSigner.INLINE, fileUrlSigner.expiryFromNow());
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

    /** Drops an edit of a published post; the published title, content, tags and files stay as they are. */
    private void discardForumRevision(ForumPost post) {
        forumAttachments.discardPending(post);
        post.setPendingTitle(null);
        post.setPendingContent(null);
        post.getPendingTags().clear();
        post.getPendingInstitutionOrder().clear();
        post.setPendingHomeInstitution(null);
        post.setPendingPartnerInstitution(null);
        post.setPendingTagsSet(null);
        post.getPendingLinks().clear();
        post.setPendingLinksSet(null);
        post.setPendingEditedAt(null);
        post.setRevisionStatus(null);
        post.setRevisionSubmittedById(null);
        post.setRevisionNote(null);
    }

    private Map<String, Object> forumReviewDetails(ForumPost post) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", post.getVersion());
        details.put("tags", post.reviewTags().stream().map(ZitounaTag::getName).sorted().toList());
        if (post.getRevisionStatus() != null) {
            details.put("revisionSubmittedById", post.getRevisionSubmittedById());
            details.put("reviewKind", "Edited post awaiting approval");
            if (post.hasRevisionTags()) {
                details.put("publishedTags", post.getTags().stream().map(ZitounaTag::getName).sorted().toList());
            }
            details.put("content", safe(post.getPendingContent()));
            details.put("publishedTitle", safe(post.getTitle()));
            details.put("publishedContent", safe(post.getContent()));
        } else {
            details.put("content", safe(post.getContent()));
        }
        // Links as pills for a new post, and one line each ("Forum post: Title") for the diff of an edit
        List<RoadmapNodeLink> reviewLinks = post.reviewLinks();
        List<RoadmapNodeLink> allLinks = new ArrayList<>(reviewLinks);
        if (post.hasRevisionLinks()) allLinks.addAll(post.getLinks());
        Map<String, RoadmapLinkService.Resolution> resolved = allLinks.isEmpty() ? Map.of()
                : roadmapLinks.resolve(allLinks, null);
        details.put("linkItems", RoadmapLinkService.toDtos(reviewLinks, resolved));
        details.put("links", linkLines(reviewLinks, resolved));
        if (post.hasRevisionLinks()) details.put("publishedLinks", linkLines(post.getLinks(), resolved));
        details.put("reviewFiles", post.getAttachments().stream()
                .map(attachment -> {
                    Map<String, Object> file = reviewFile(attachment.getOriginalFilename(),
                            "/api/admin/previews/forum-files/" + attachment.getId(),
                            attachment.getMimeType(), attachment.getSizeBytes(), attachment.getStoredFilename());
                    // What the edit under review does to the published files.
                    if (attachment.isPendingAdd()) file.put("change", "added");
                    else if (attachment.isPendingRemove()) file.put("change", "removed");
                    return file;
                })
                .toList());
        return details;
    }

    private static List<String> linkLines(List<RoadmapNodeLink> links, Map<String, RoadmapLinkService.Resolution> resolved) {
        String lines = RoadmapLinkService.describe(links, resolved);
        return lines == null ? List.of() : List.of(lines.split("\n"));
    }

    /** Files an administrator can download for review through the admin-only preview routes. */
    private Map<String, Object> reviewFile(String filename, String contentUrl, String mimeType, Long sizeBytes, String storedName) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("filename", filename == null || filename.isBlank() ? "review-file" : filename);
        file.put("contentUrl", contentUrl);
        file.put("mimeType", safe(mimeType));
        file.put("sizeBytes", sizeBytes);
        if (PdfArtifacts.isRendered(storedName)) file.put("rendered", true);
        return file;
    }

    private ZitounaDtos.ModerationQueueItem queueItem(String area, Long id, String title, User author,
                                                      ModerationStatus status, LocalDateTime submittedAt,
                                                      Map<String, Object> details, Set<ZitounaTag> tags,
                                                      List<ZitounaTag> institutionOrder) {
        Map<String, Object> withTags = new LinkedHashMap<>(details);
        withTags.put("tagItems", tags(tags));
        withTags.put("institutionOrder", orderIds(institutionOrder));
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