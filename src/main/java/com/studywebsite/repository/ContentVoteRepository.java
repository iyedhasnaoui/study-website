package com.studywebsite.repository;

import com.studywebsite.model.ContentVote;
import com.studywebsite.model.VoteTarget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

public interface ContentVoteRepository extends JpaRepository<ContentVote, Long> {

    /** Rows of {@code [targetId, count]} for the given items (items without votes are left out). */
    @Query("select v.targetId, count(v) from ContentVote v "
            + "where v.targetType = :type and v.targetId in :ids group by v.targetId")
    List<Object[]> countByTargets(@Param("type") VoteTarget type, @Param("ids") Collection<Long> ids);

    @Query("select v.targetId from ContentVote v "
            + "where v.user.id = :userId and v.targetType = :type and v.targetId in :ids")
    List<Long> findVotedTargets(@Param("userId") Long userId, @Param("type") VoteTarget type,
                                @Param("ids") Collection<Long> ids);

    boolean existsByUser_IdAndTargetTypeAndTargetId(Long userId, VoteTarget type, Long targetId);

    @Modifying
    @Transactional
    @Query("delete from ContentVote v where v.user.id = :userId and v.targetType = :type and v.targetId = :id")
    int deleteVote(@Param("userId") Long userId, @Param("type") VoteTarget type, @Param("id") Long targetId);

    @Modifying
    @Transactional
    @Query("delete from ContentVote v where v.targetType = :type and v.targetId in :ids")
    int deleteByTargets(@Param("type") VoteTarget type, @Param("ids") Collection<Long> ids);
}
