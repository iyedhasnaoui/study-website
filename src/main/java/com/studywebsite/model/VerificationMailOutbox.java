package com.studywebsite.model;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
@Entity
@Table(name="verification_mail_outbox", indexes=@Index(name="verification_mail_due_idx", columnList="next_attempt_at"))
@Getter @Setter
public class VerificationMailOutbox {
    @Id @Column(length=64) private String tokenHash;
    @Column(nullable=false, length=254) private String email;
    @Column(nullable=false, length=512) private String encryptedToken;
    @Column(nullable=false) private Instant expiresAt;
    @Column(nullable=false) private Instant nextAttemptAt;
    @Column(nullable=false) private int attempts;
}
