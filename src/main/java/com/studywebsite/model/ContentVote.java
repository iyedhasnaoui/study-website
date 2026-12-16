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
 * One member's upvote of a forum post, forum reply, learning material or roadmap. One per member and item.
 * The vote belongs to the item, not to a version of it, so it stays when an edit is approved.
 */
@Entity
@Table(name = "content_votes",
        uniqueConstraints = @UniqueConstraint(name = "uk_content_votes_user_target",
                columnNames = {"user_id", "target_type", "target_id"}),
        indexes = @Index(name = "idx_content_votes_target", columnList = "target_type, target_id"))
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ContentVote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", length = 16, nullable = false)
    private VoteTarget targetType;

    @Column(name = "target_id", nullable = false)
    private Long targetId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
