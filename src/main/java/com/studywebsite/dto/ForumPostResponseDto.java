package com.studywebsite.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import com.studywebsite.model.ModerationStatus;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ForumPostResponseDto {
    private Long id;
    private String title;
    private String content;
    private Long authorId;
    private String authorUsername;
    private List<String> tags;
    /** The same tags with what the tag input needs to edit them. */
    private List<RoadmapTagDto> tagItems;
    /** Ids of the institution tags in their chosen order (1st = home, 2nd = partner). */
    private List<Long> institutionOrder;
    private ModerationStatus moderationStatus;
    private String moderationNote;
    private List<ForumAttachmentResponseDto> attachments;
    /** Links with their targets' current titles; the author sees those of their edit under review. */
    private List<RoadmapNodeLinkDto> links;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime editedAt;
    /** Author only: when their last edit was rejected (and discarded), with the administrator's note. */
    private LocalDateTime editRejectedAt;
    private String editRejectionNote;
    /** Author only: the administrator's note from accepting this. */
    private String approvalNote;
    /** True when this is the viewer's own pending edit; readers still see the approved version. */
    private boolean pendingRevision;
    private Integer replyCount;
    /** Upvotes of the published post; null when it isn't published (nothing to upvote). */
    private Long upvotes;
    /** True when the viewer upvoted it. */
    private boolean upvoted;
}

