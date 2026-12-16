package com.studywebsite.dto;

import com.studywebsite.model.RoadmapLinkTarget;
import com.studywebsite.model.RoadmapNodeVouch;
import jakarta.validation.constraints.Size;

/**
 * {@code username} empty: the signed-in member vouches for themselves. {@code targetType} + {@code targetId}:
 * optionally one of the member's own published submissions (FORUM, MATERIAL or ROADMAP).
 */
public record RoadmapVouchRequest(
        @Size(max = 100) String username,
        @Size(max = RoadmapNodeVouch.MAX_NOTE) String note,
        RoadmapLinkTarget targetType,
        Long targetId
) {
}
