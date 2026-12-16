package com.studywebsite.dto;

import com.studywebsite.model.RoadmapLinkTarget;

/**
 * A link on a roadmap step as readers get it. For inside links {@code title} is the target's current
 * title, and {@code available} is false when the target was deleted or is no longer public
 * (then {@code title} is null and the step shows "Content removed").
 */
public record RoadmapNodeLinkDto(
        RoadmapLinkTarget targetType,
        Long targetId,
        String url,
        String label,
        String title,
        boolean available
) {
}
