package com.studywebsite.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "roadmaps")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Roadmap {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    @Column(name = "title")
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "moderation_status", length = 24)
    @Builder.Default
    private ModerationStatus moderationStatus = ModerationStatus.PENDING;

    @Column(name = "moderation_note", columnDefinition = "TEXT")
    private String moderationNote;

    /**
     * Optimistic-lock version. Every change a reviewer has to see (including node/edge-only edits,
     * see RoadmapService#markChangedForReview) bumps it, and approval must name the version reviewed.
     */
    @Version
    @Column(name = "version", nullable = false, columnDefinition = "bigint default 0")
    private long version;

    @ManyToMany
    @JoinTable(
            name = "roadmap_tags",
            joinColumns = @JoinColumn(name = "roadmap_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<ZitounaTag> tags = new HashSet<>();

    // An edit of an approved roadmap is a complete pending copy; the published roadmap stays public until it is approved.
    @Enumerated(EnumType.STRING)
    @Column(name = "revision_status", length = 24)
    private ModerationStatus revisionStatus;

    // An administrator may submit an edit on behalf of another author.
    @Column(name = "revision_submitted_by_id")
    private Long revisionSubmittedById;

    @Column(name = "revision_note", columnDefinition = "TEXT")
    private String revisionNote;

    /** When the author's last edit was rejected (and discarded); shown only to the author until their next edit. */
    @Column(name = "edit_rejected_at")
    private LocalDateTime editRejectedAt;

    @Column(name = "edit_rejection_note", columnDefinition = "TEXT")
    private String editRejectionNote;

    /** The administrator's note when this was accepted; shown only to the author until their next edit. */
    @Column(name = "approval_note", columnDefinition = "TEXT")
    private String approvalNote;

    /** The last change readers saw; pending or rejected edits don't move it. Null means updatedAt. */
    @Column(name = "published_updated_at")
    private LocalDateTime publishedUpdatedAt;

    /** The date readers see as "updated": unaffected by edits still under review. */
    public LocalDateTime publicUpdatedAt() {
        return publishedUpdatedAt != null ? publishedUpdatedAt : updatedAt;
    }

    @Column(name = "pending_title")
    private String pendingTitle;

    @Column(name = "pending_description", columnDefinition = "TEXT")
    private String pendingDescription;

    /** The pending nodes and edges as JSON, see RoadmapRevisionService. */
    @Column(name = "pending_graph", columnDefinition = "TEXT")
    @JsonIgnore
    private String pendingGraph;

    @ManyToMany
    @JoinTable(
            name = "roadmap_pending_tags",
            joinColumns = @JoinColumn(name = "roadmap_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<ZitounaTag> pendingTags = new HashSet<>();

    /** The institutions in their chosen order (1st = home, 2nd = partner/host); see TagService.AppliedTags. */
    @ManyToMany
    @JoinTable(
            name = "roadmap_pending_institution_order",
            joinColumns = @JoinColumn(name = "roadmap_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @OrderColumn(name = "position")
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.util.List<ZitounaTag> pendingInstitutionOrder = new java.util.ArrayList<>();

    /** The institutions in their chosen order (1st = home, 2nd = partner/host); see TagService.AppliedTags. */
    @ManyToMany
    @JoinTable(
            name = "roadmap_institution_order",
            joinColumns = @JoinColumn(name = "roadmap_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @OrderColumn(name = "position")
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.util.List<ZitounaTag> institutionOrder = new java.util.ArrayList<>();

    /** The tags under review: the pending revision's, or the published ones. */
    public Set<ZitounaTag> reviewTags() {
        return revisionStatus != null ? pendingTags : tags;
    }

    /** The institution order under review: the pending revision's, or the published one. */
    public java.util.List<ZitounaTag> reviewInstitutionOrder() {
        return revisionStatus != null ? pendingInstitutionOrder : institutionOrder;
    }

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "roadmap")
    @JsonIgnore
    private List<RoadmapNode> nodes = new ArrayList<>();
}

