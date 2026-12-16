package com.studywebsite.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "forum_posts")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ForumPost {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    // Set only when the author or an admin edits the content; moderation leaves it alone.
    @Column(name = "edited_at")
    private LocalDateTime editedAt;

    @Column(name = "title")
    private String title;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "moderation_status", length = 24)
    @Builder.Default
    private ModerationStatus moderationStatus = ModerationStatus.PENDING;

    @Column(name = "moderation_note", columnDefinition = "TEXT")
    private String moderationNote;

    // Public title/content remain unchanged while an approved post has a proposed edit.
    @Column(name = "pending_title")
    private String pendingTitle;

    @Column(name = "pending_content", columnDefinition = "TEXT")
    private String pendingContent;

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

    /** When the pending edit was made; becomes editedAt once it is approved. */
    @Column(name = "pending_edited_at")
    private LocalDateTime pendingEditedAt;

    /** True when the pending revision carries its own tags; otherwise it keeps the published ones. */
    @Column(name = "pending_tags_set")
    private Boolean pendingTagsSet;

    @ManyToMany
    @JoinTable(
            name = "forum_post_pending_tags",
            joinColumns = @JoinColumn(name = "post_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<ZitounaTag> pendingTags = new HashSet<>();

    /** The institutions in their chosen order (1st = home, 2nd = partner/host); see TagService.AppliedTags. */
    @ManyToMany
    @JoinTable(
            name = "forum_post_pending_institution_order",
            joinColumns = @JoinColumn(name = "post_id"),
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
            name = "forum_post_institution_order",
            joinColumns = @JoinColumn(name = "post_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @OrderColumn(name = "position")
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.util.List<ZitounaTag> institutionOrder = new java.util.ArrayList<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pending_home_institution_tag_id")
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ZitounaTag pendingHomeInstitution;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pending_partner_institution_tag_id")
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ZitounaTag pendingPartnerInstitution;

    /** Whether a pending revision exists and changes the tags. */
    public boolean hasRevisionTags() {
        return revisionStatus != null && Boolean.TRUE.equals(pendingTagsSet);
    }

    /** The tags under review: the revision's own tags, or the published ones. */
    public Set<ZitounaTag> reviewTags() {
        return hasRevisionTags() ? pendingTags : tags;
    }

    /** The institution order under review; posts saved before the order existed fall back to home and partner. */
    public java.util.List<ZitounaTag> reviewInstitutionOrder() {
        boolean pending = hasRevisionTags();
        java.util.List<ZitounaTag> order = pending ? pendingInstitutionOrder : institutionOrder;
        if (order != null && !order.isEmpty()) return order;
        return java.util.stream.Stream.of(pending ? pendingHomeInstitution : homeInstitution,
                pending ? pendingPartnerInstitution : partnerInstitution).filter(java.util.Objects::nonNull).toList();
    }

    /**
     * Links to site content ("inside the tag") and web pages ("outside the tag"), like on roadmap steps.
     * Eager (one subselect for all posts loaded together), since posts are mapped after their transaction.
     */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "forum_post_links", joinColumns = @JoinColumn(name = "post_id"))
    @OrderColumn(name = "position")
    @OnDelete(action = OnDeleteAction.CASCADE)
    @Fetch(FetchMode.SUBSELECT)
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<RoadmapNodeLink> links = new ArrayList<>();

    /** The links of the edit under review, when it changes them ({@link #pendingLinksSet}). */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "forum_post_pending_links", joinColumns = @JoinColumn(name = "post_id"))
    @OrderColumn(name = "position")
    @OnDelete(action = OnDeleteAction.CASCADE)
    @Fetch(FetchMode.SUBSELECT)
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<RoadmapNodeLink> pendingLinks = new ArrayList<>();

    /** True when the pending revision carries its own links; otherwise it keeps the published ones. */
    @Column(name = "pending_links_set")
    private Boolean pendingLinksSet;

    /** Whether a pending revision exists and changes the links. */
    public boolean hasRevisionLinks() {
        return revisionStatus != null && Boolean.TRUE.equals(pendingLinksSet);
    }

    /** The links under review: the revision's own links, or the published ones. */
    public List<RoadmapNodeLink> reviewLinks() {
        return hasRevisionLinks() ? pendingLinks : links;
    }

    @Version
    @Column(name = "version", nullable = false, columnDefinition = "bigint default 0")
    private long version;

    @ManyToMany
    @JoinTable(
            name = "forum_post_tags",
            joinColumns = @JoinColumn(name = "post_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id")
    )
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Set<ZitounaTag> tags = new HashSet<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "home_institution_tag_id")
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ZitounaTag homeInstitution;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "partner_institution_tag_id")
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ZitounaTag partnerInstitution;

    @OneToMany(mappedBy = "post", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC")
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<ForumAttachment> attachments = new ArrayList<>();

    @OneToMany(mappedBy = "post", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC")
    @Builder.Default
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<ForumReply> replies = new ArrayList<>();
}

