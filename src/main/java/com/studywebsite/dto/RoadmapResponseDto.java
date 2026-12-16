package com.studywebsite.dto;

import com.studywebsite.model.ModerationStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RoadmapResponseDto {
    private Long id;
    private Long authorId;
    private String authorUsername;
    private String title;
    private String description;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @Builder.Default
    private List<RoadmapNodeResponseDto> nodes = new ArrayList<>();

    @Builder.Default
    private List<RoadmapEdgeResponseDto> edges = new ArrayList<>();

    @Builder.Default
    private List<String> tags = new ArrayList<>();
    private List<RoadmapTagDto> tagItems;
    /** Ids of the institution tags in their chosen order (1st = home, 2nd = partner). */
    private List<Long> institutionOrder;

    private ModerationStatus moderationStatus;
    private String moderationNote;

    /** True when this is the viewer's own pending edit; readers still see the approved version. */
    private boolean pendingRevision;

    /** Author only: when their last edit was rejected (and discarded), with the administrator's note. */
    private LocalDateTime editRejectedAt;
    private String editRejectionNote;
    /** Author only: the administrator's note from accepting this. */
    private String approvalNote;

    /** Upvotes of the published roadmap; null when it isn't published (nothing to upvote). */
    private Long upvotes;
    /** True when the viewer upvoted it. */
    private boolean upvoted;
}
