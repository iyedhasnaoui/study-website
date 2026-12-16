package com.studywebsite.dto;

import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.RoadmapLinkTarget;

/**
 * A member confirming a roadmap step, as the viewer may see it. Readers get only accepted vouches; the
 * people involved (the member, who added it, the roadmap's author, administrators) also see pending and
 * rejected ones. {@code targetType}/{@code targetId}/{@code targetTitle}: the member's own submission
 * (forum post, learning material or roadmap) linked to it; all null when none, or when it is gone or no
 * longer public. {@code canRemove}: the viewer may take it away.
 */
public record RoadmapNodeVouchDto(
        Long id,
        Long voucherId,
        String voucherUsername,
        String note,
        RoadmapLinkTarget targetType,
        Long targetId,
        String targetTitle,
        ModerationStatus status,
        String decisionNote,
        boolean canRemove
) {
}
