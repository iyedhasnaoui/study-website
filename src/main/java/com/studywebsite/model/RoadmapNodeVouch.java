package com.studywebsite.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

/**
 * A member confirming they did a roadmap step ("Confirmed by …"). Readers see it only once an administrator
 * accepted it. Removed together with the step (and with the member's account).
 */
@Entity
@Table(name = "roadmap_node_vouches", indexes = @Index(name = "idx_roadmap_node_vouches_node", columnList = "node_id"))
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RoadmapNodeVouch {

    public static final int MAX_NOTE = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private long version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "node_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private RoadmapNode node;

    /** The member who did the step. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "voucher_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User voucher;

    @Column(name = "note", length = MAX_NOTE)
    private String note;

    /**
     * Optional: one of the voucher's own submissions about the step (forum post, learning material or
     * roadmap). Read live; one that was removed or is no longer public is left out.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", length = 16)
    private RoadmapLinkTarget targetType;

    @Column(name = "target_id")
    private Long targetId;

    /** PENDING, APPROVED or REJECTED. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 24, nullable = false)
    @Builder.Default
    private ModerationStatus status = ModerationStatus.PENDING;

    /** Who added it: the voucher themselves, or the roadmap's author or an administrator. */
    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "decided_by_id")
    private Long decidedById;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_note", length = 2000)
    private String decisionNote;
}
