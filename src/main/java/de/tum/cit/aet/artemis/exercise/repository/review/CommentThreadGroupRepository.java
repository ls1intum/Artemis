package de.tum.cit.aet.artemis.exercise.repository.review;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.review.CommentThreadGroup;

/**
 * Spring Data repository for the CommentThreadGroup entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CommentThreadGroupRepository extends ArtemisJpaRepository<CommentThreadGroup, Long> {

    @Query("""
            SELECT threadGroup.exercise.id
            FROM CommentThreadGroup threadGroup
            WHERE threadGroup.id = :groupId
            """)
    Optional<Long> findExerciseIdById(@Param("groupId") long groupId);

    /**
     * Delete a thread group. Its threads stay and lose their group ({@code ON DELETE SET NULL}).
     *
     * @param groupId the group id
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CommentThreadGroup threadGroup
            WHERE threadGroup.id = :groupId
            """)
    void deleteGroup(@Param("groupId") long groupId);

    /**
     * Delete a thread group if it has no threads.
     *
     * @param groupId the group id
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CommentThreadGroup threadGroup
            WHERE threadGroup.id = :groupId
                AND NOT EXISTS (SELECT ct.id FROM CommentThread ct WHERE ct.group.id = :groupId)
            """)
    void deleteIfEmpty(@Param("groupId") long groupId);
}
