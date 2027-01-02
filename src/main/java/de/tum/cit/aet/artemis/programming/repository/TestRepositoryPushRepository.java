package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPush;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TestRepositoryPushRepository extends ArtemisJpaRepository<TestRepositoryPush, Long> {

    @Transactional
    @Modifying
    @Query("""
            UPDATE TestRepositoryPush p
            SET p.actor = NULL
            WHERE p.actor IS NOT NULL AND p.acceptedAt < :cutoff
            """)
    void clearActorsBefore(@Param("cutoff") ZonedDateTime cutoff);

    @Query("""
            SELECT p.id
            FROM TestRepositoryPush p
            WHERE p.exercise.id = :exerciseId
                AND p.newSha = :sha
                AND p.origin = SANDBOX
            """)
    Optional<Long> findSandboxPush(@Param("exerciseId") long exerciseId, @Param("sha") String sha);

    // Historical records are inserted by source. Page by date, with id as a stable tiebreaker for equal timestamps.
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO$EntryDTO(
                p.id, p.acceptedAt, p.origin, p.branch, p.previousSha, p.newSha, actor.login)
            FROM TestRepositoryPush p
                LEFT JOIN p.actor actor ON p.acceptedAt >= :actorCutoff
                LEFT JOIN TestRepositoryPush boundary ON boundary.id = :beforeId AND boundary.exercise.id = :exerciseId
            WHERE p.exercise.id = :exerciseId
                AND (:beforeId IS NULL OR p.acceptedAt < boundary.acceptedAt
                    OR (p.acceptedAt = boundary.acceptedAt AND p.id < boundary.id))
            ORDER BY p.acceptedAt DESC, p.id DESC
            """)
    List<TestRepositoryPushPageDTO.EntryDTO> findHistory(@Param("exerciseId") long exerciseId, @Param("beforeId") Long beforeId, @Param("actorCutoff") ZonedDateTime actorCutoff,
            Pageable page);
}
