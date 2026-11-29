package com.studywebsite.repository;
import com.studywebsite.model.VerificationMailOutbox;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
public interface VerificationMailOutboxRepository extends JpaRepository<VerificationMailOutbox,String> {
    @Query("select m.tokenHash from VerificationMailOutbox m where m.nextAttemptAt <= :now and m.expiresAt > :now order by m.nextAttemptAt, m.tokenHash")
    List<String> due(@Param("now") Instant now, Pageable page);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from VerificationMailOutbox m where m.tokenHash = :hash")
    Optional<VerificationMailOutbox> lock(@Param("hash") String hash);
    @Modifying @Query("delete from VerificationMailOutbox m where m.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
