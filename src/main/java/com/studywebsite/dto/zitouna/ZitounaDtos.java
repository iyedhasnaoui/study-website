package com.studywebsite.dto.zitouna;

import com.studywebsite.dto.TagSelectionDto;
import com.studywebsite.model.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ZitounaDtos {
    private ZitounaDtos() {
    }

    public record TagTypeResponse(
            Long id,
            String name,
            TagField field,
            Integer minimumInstitutions,
            Integer minimumPrograms,
            Boolean active,
            List<String> institutionLabels
    ) {
    }

    public record TagTypeRequest(
            @NotBlank @Size(max = 80) String name,
            @NotNull TagField field,
            @Min(0) @Max(10) Integer minimumInstitutions,
            @Min(0) @Max(10) Integer minimumPrograms,
            Boolean active,
            @Size(max = 10) List<@Size(max = 40) String> institutionLabels
    ) {
        public TagTypeRequest(String name, TagField field, Integer minimumInstitutions, Integer minimumPrograms,
                              Boolean active) {
            this(name, field, minimumInstitutions, minimumPrograms, active, null);
        }
    }

    public record TagResponse(
            Long id,
            String name,
            TagField field,
            String type,
            Long parentId,
            String parentName,
            TagStatus status,
            List<String> aliases,
            String decisionReason
    ) {
    }

    public record TagProposalRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull TagField field,
            Long parentId,
            Long typeId
    ) {
        public TagProposalRequest(String name, TagField field, Long parentId) {
            this(name, field, parentId, null);
        }
    }

    public record TagCreateRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull Long typeId,
            Long parentId,
            List<@NotBlank @Size(max = 120) String> aliases
    ) {
    }

    public record TagDecisionRequest(
            @NotNull Long typeId,
            List<@Size(max = 120) String> aliases,
            @Size(max = 1000) String reason
    ) {
    }

    public record TagUpdateRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull Long typeId
    ) {
    }

    /** {@code affected}: published contributions that stop following the tag rules (they become "needs fixing"). */
    public record TagEditImpactResponse(int affected) {
    }

    public record TagUpdateResponse(TagResponse tag, int needsFixing) {
    }

    public record TagMergeRequest(
            @NotNull @Size(min = 2) List<Long> ids,
            @NotBlank @Size(max = 120) String name,
            @NotNull Long typeId,
            @NotNull TagField field
    ) {
    }

    public record FeedItemResponse(
            String area,
            Long id,
            String title,
            String excerpt,
            Long authorId,
            String authorUsername,
            LocalDateTime updatedAt,
            ModerationStatus moderationStatus,
            List<TagResponse> tags
    ) {
    }

    public record LearningMaterialRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 5000) String description,
            @NotNull ResourceType type,
            @Size(max = 120)
            @Pattern(regexp = "^$|^(?:[1-3](?:\\.\\d)?|4(?:\\.0)?)$", message = "Grade must be between 1.0 and 4.0 with at most one decimal place")
            String gradeNote,
            @Size(max = 3000) String solutionApproach,
            @Size(max = 3000) String methodUsed,
            @Size(max = 3000) String roadmapFollowed,
            @Valid TagSelectionDto tags
    ) {
    }

    public record LearningMaterialResponse(
            Long id,
            String title,
            String description,
            ResourceType type,
            String originalFilename,
            String contentType,
            Long sizeBytes,
            String gradeNote,
            String solutionApproach,
            String methodUsed,
            String roadmapFollowed,
            Long authorId,
            String authorUsername,
            ModerationStatus moderationStatus,
            String moderationNote,
            List<TagResponse> tags,
            /* Ids of the institution tags in their chosen order (1st = home, 2nd = partner). */
            List<Long> institutionOrder,
            String thumbnailUrl,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            /* True when this is the owner's own pending edit; readers still see the approved version. */
            boolean pendingRevision,
            /* Owner only: when their last edit was rejected (and discarded), with the administrator's note. */
            LocalDateTime editRejectedAt,
            String editRejectionNote,
            /* Owner only: the pending edit replaces the file; the file fields above describe the new one. */
            boolean pendingFile,
            boolean deletionRequested,
            /* Owner only: the administrator's note from accepting this. */
            String approvalNote,
            /* Owner only: when an administrator rejected their deletion request, with the note. */
            LocalDateTime deletionRejectedAt,
            String deletionRejectionNote,
            /* Upvotes of the published material; null when it isn't published (nothing to upvote). */
            Long upvotes,
            /* True when the viewer upvoted it. */
            boolean upvoted
    ) {
        /** Published means approved, or approved with the owner's edit under review (the published copy stays). */
        public boolean published() {
            return pendingRevision || moderationStatus == null || moderationStatus == ModerationStatus.APPROVED;
        }

        public LearningMaterialResponse withVotes(Long upvotes, boolean upvoted) {
            return new LearningMaterialResponse(id, title, description, type, originalFilename, contentType, sizeBytes,
                    gradeNote, solutionApproach, methodUsed, roadmapFollowed, authorId, authorUsername, moderationStatus,
                    moderationNote, tags, institutionOrder, thumbnailUrl, createdAt, updatedAt, pendingRevision,
                    editRejectedAt, editRejectionNote, pendingFile, deletionRequested, approvalNote, deletionRejectedAt,
                    deletionRejectionNote, upvotes, upvoted);
        }
    }

    public record FaqRequest(
            @NotBlank @Size(max = 300) String question,
            @NotBlank @Size(max = 10000) String answer,
            Boolean published,
            @Valid TagSelectionDto tags
    ) {
    }

    public record FaqResponse(
            Long id,
            String question,
            String answer,
            Boolean published,
            List<TagResponse> tags,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ModerationDecisionRequest(
            @Size(max = 2000) String note,
            Long version
    ) {
    }

    public record ModerationQueueItem(
            String area,
            Long id,
            String title,
            Long authorId,
            String authorUsername,
            ModerationStatus status,
            LocalDateTime submittedAt,
            Map<String, Object> details
    ) {
    }

    public record PaginatedResponse<T>(
            List<T> content,
            int page,
            int size,
            long total,
            int totalPages
    ) {
        public PaginatedResponse(List<T> content, int page, int size, long total) {
            this(content, page, size, total, size == 0 ? 0 : (int) Math.ceil((double) total / size));
        }
    }
}
