package com.studywebsite.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A link on a roadmap step. Inside links ({@code targetType} set) point at site content by id and take
 * its current title when read; outside links carry an http(s) {@code url} and an optional label.
 */
@Embeddable
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RoadmapNodeLink {

    public static final int MAX_PER_NODE = 10;
    public static final int MAX_URL = 2000;
    public static final int MAX_LABEL = 120;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", length = 16)
    private RoadmapLinkTarget targetType;

    @Column(name = "target_id")
    private Long targetId;

    @Column(name = "url", length = MAX_URL)
    private String url;

    @Column(name = "label", length = MAX_LABEL)
    private String label;

    public boolean isInternal() {
        return targetType != null;
    }

    public RoadmapNodeLink copy() {
        return new RoadmapNodeLink(targetType, targetId, url, label);
    }
}
