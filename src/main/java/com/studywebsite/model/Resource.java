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
@Table(name = "resources")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Resource {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    @Column(name = "title")
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "original_filename")
    private String originalFilename;

    @Column(name = "content_type")
    private String contentType;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    /** File name of the generated first-page thumbnail (PDFs only); null when none could be made. */
    @Column(name = "thumbnail_filename", length = 80)
    private String thumbnailFilename;

    /** Null until the upload has been scanned; only CLEAN files can be fetched. */
    @Enumerated(EnumType.STRING)
    @Column(name = "scan_status", length = 16)
    private ScanStatus scanStatus;

    @Column(name = "grade_note")
    private String gradeNote;

    @Column(name = "solution_approach", columnDefinition = "TEXT")
    private String solutionApproach;

    @Column(name = "method_used", columnDefinition = "TEXT")
    private String methodUsed;

    @Column(name = "roadmap_followed", columnDefinition = "TEXT")
    private String roadmapFollowed;

    @Enumerated(EnumType.STRING)
    @Column(name = "moderation_status", length = 24)
    @Builder.Default
    private ModerationStatus moderationStatus = ModerationStatus.PENDING;

    @Column(name = "moderation_note", columnDefinition = "TEXT")
    private String moderationNote;

    @ManyToMany
    @JoinTable(
            name = "resource_tags",
            joinColumns = @JoinColumn(name = "resource_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<ZitounaTag> tags = new HashSet<>();

    // An owner's edit of an approved material waits here; the published fields stay public until it is approved.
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

    /** When an administrator rejected the author's request to delete this material, with their note. */
    @Column(name = "deletion_rejected_at")
    private LocalDateTime deletionRejectedAt;

    @Column(name = "deletion_rejection_note", columnDefinition = "TEXT")
    private String deletionRejectionNote;

    /** Only the latest note is kept: a new edit, request or decision replaces the others. */
    public void clearAuthorNotes() {
        approvalNote = null;
        editRejectedAt = null;
        editRejectionNote = null;
        deletionRejectedAt = null;
        deletionRejectionNote = null;
    }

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

    @Column(name = "pending_grade_note")
    private String pendingGradeNote;

    @Column(name = "pending_solution_approach", columnDefinition = "TEXT")
    private String pendingSolutionApproach;

    @Column(name = "pending_method_used", columnDefinition = "TEXT")
    private String pendingMethodUsed;

    @Column(name = "pending_roadmap_followed", columnDefinition = "TEXT")
    private String pendingRoadmapFollowed;

    /*
     * A replacement file uploaded with an edit of an approved material. It passed the same checks as a new upload
     * (scan, inspection, PDF re-render) before it was stored, so it is clean; readers keep the published file until
     * the edit is approved. Null when the edit keeps the file.
     */
    @Column(name = "pending_path")
    private String pendingPath;

    @Column(name = "pending_original_filename")
    private String pendingOriginalFilename;

    @Column(name = "pending_content_type")
    private String pendingContentType;

    @Column(name = "pending_size_bytes")
    private Long pendingSizeBytes;

    @Column(name = "pending_thumbnail_filename", length = 80)
    private String pendingThumbnailFilename;

    @Enumerated(EnumType.STRING)
    @Column(name = "pending_type", length = 16)
    private ResourceType pendingType;

    /** Set while the author's request to delete this approved material waits for an administrator. */
    @Column(name = "deletion_requested_at")
    private LocalDateTime deletionRequestedAt;

    public boolean isDeletionRequested() {
        return deletionRequestedAt != null;
    }

    /** True while an edit under review replaces the file. */
    public boolean hasPendingFile() {
        return pendingPath != null;
    }

    @ManyToMany
    @JoinTable(
            name = "resource_pending_tags",
            joinColumns = @JoinColumn(name = "resource_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<ZitounaTag> pendingTags = new HashSet<>();

    /** The institutions in their chosen order (1st = home, 2nd = partner/host); see TagService.AppliedTags. */
    @ManyToMany
    @JoinTable(
            name = "resource_pending_institution_order",
            joinColumns = @JoinColumn(name = "resource_id"),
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
            name = "resource_institution_order",
            joinColumns = @JoinColumn(name = "resource_id"),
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

    @Enumerated(EnumType.STRING)
    @Column(name = "type")
    private ResourceType type;

    @Column(name = "path")
    private String path;

    @OneToMany(mappedBy = "resource")
    @JsonIgnore
    @Builder.Default
    private List<ResourceRating> ratings = new ArrayList<>();
}

