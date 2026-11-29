package com.studywebsite.repository;

import com.studywebsite.model.PendingRegistration;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PendingRegistrationRepository extends JpaRepository<PendingRegistration, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PendingRegistration> findByTokenHash(String tokenHash);

    @Modifying(flushAutomatically = true)
    @Query("delete from PendingRegistration registration where registration.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
