package com.studywebsite.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

@Entity
@Table(name = "forum_attachments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ForumAttachment {

    public static final String PENDING_ADD = "PENDING_ADD";
    public static final String PENDING_REMOVE = "PENDING_REMOVE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ForumPost post;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reply_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ForumReply reply;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(name = "stored_filename", nullable = false, unique = true, length = 180)
    private String storedFilename;

    @Column(name = "mime_type", nullable = false, length = 120)
    private String mimeType;

    @Enumerated(EnumType.STRING)
    @Column(name = "attachment_type", nullable = false, length = 20)
    private ForumAttachmentType type;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    /** Null until the upload has been scanned; only CLEAN files get signed links. */
    @Enumerated(EnumType.STRING)
    @Column(name = "scan_status", length = 16)
    private ScanStatus scanStatus;

    /**
     * Change of a published post's files that waits for review: {@link #PENDING_ADD} (uploaded, visible only to
     * the uploader and admins) or {@link #PENDING_REMOVE} (still public until approval). Null = published as is.
     * A plain string so no CHECK constraint has to be maintained by hand.
     */
    @Column(name = "revision_state", length = 20)
    private String revisionState;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Uploaded with an edit under review; not part of the published post yet. */
    public boolean isPendingAdd() {
        return PENDING_ADD.equals(revisionState);
    }

    /** Published, but an edit under review removes it. */
    public boolean isPendingRemove() {
        return PENDING_REMOVE.equals(revisionState);
    }
}
