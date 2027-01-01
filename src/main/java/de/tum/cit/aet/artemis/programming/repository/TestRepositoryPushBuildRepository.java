package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.Dispatch;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TestRepositoryPushBuildRepository extends ArtemisJpaRepository<TestRepositoryPushBuild, Long> {

    @Transactional
    @Modifying
    @Query("""
            UPDATE TestRepositoryPushBuild link
            SET link.dispatch = :dispatch
            WHERE link.id = :id
            """)
    void setDispatch(@Param("id") long id, @Param("dispatch") Dispatch dispatch);

    // A replay of a result cannot overwrite a verified checkout. Imported links have no live dispatch.
    @Transactional
    @Modifying
    @Query("""
            UPDATE TestRepositoryPushBuild link
            SET link.checkedOutTestsCommitHash = :revision
            WHERE link.job = :job AND link.dispatch IS NOT NULL AND link.checkedOutTestsCommitHash IS NULL
            """)
    void recordCheckout(BuildJob job, String revision);

    // Retries and template follow-ups belong to the whole build group. A surviving sibling link is sufficient,
    // but revision-only matches from the backfill must never become live triggers.
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild$TestPushBuildContext(link.push.id, link.submissionId)
            FROM BuildJob source
                JOIN BuildJob j ON j.id = source.id OR j.buildGroupId = source.buildGroupId
                JOIN TestRepositoryPushBuild link ON link.job = j
            WHERE source.buildJobId = :jobId
                AND source.exerciseId = :exerciseId
                AND source.triggeredByPushTo = TESTS
                AND source.participationId = j.participationId
                AND source.repositoryType = j.repositoryType
                AND j.exerciseId = :exerciseId
                AND link.push.origin NOT IN (HISTORICAL, INFERRED)
                AND link.push.exercise.id = :exerciseId
                AND j.repositoryType = link.target
                AND j.triggeredByPushTo = TESTS
                AND ((link.target = SOLUTION AND EXISTS (SELECT 1 FROM SolutionProgrammingExerciseParticipation s WHERE s.exercise.id = :exerciseId AND s.id = j.participationId))
                    OR (link.target = TEMPLATE AND EXISTS (SELECT 1 FROM TemplateProgrammingExerciseParticipation t WHERE t.exercise.id = :exerciseId AND t.id = j.participationId)))
            """)
    Optional<TestPushBuildContext> findContext(@Param("exerciseId") long exerciseId, @Param("jobId") String jobId);

    // The backfill copied the result’s submission ID. Only a live dispatch has an independently recorded expectation.
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO$BuildDTO(
                link.id, link.push.id, j.buildJobId, link.target, link.requestedAt, link.dispatch, j.buildStatus, link.attempt,
                link.requestedTestsCommitHash, link.checkedOutTestsCommitHash,
                CASE WHEN link.push.origin NOT IN (HISTORICAL, INFERRED) AND r.submission.id = link.submissionId THEN r.successful ELSE NULL END,
                CASE WHEN link.push.origin NOT IN (HISTORICAL, INFERRED) AND r.submission.id <> link.submissionId THEN TRUE ELSE FALSE END)
            FROM TestRepositoryPushBuild link
                LEFT JOIN link.job j
                LEFT JOIN j.result r
            WHERE link.push.exercise.id = :exerciseId
                AND link.push.id IN :pushIds
                AND (j IS NULL OR (j.exerciseId = :exerciseId AND j.repositoryType = link.target AND j.triggeredByPushTo = TESTS
                    AND ((link.target = SOLUTION AND EXISTS (SELECT 1 FROM SolutionProgrammingExerciseParticipation s WHERE s.exercise.id = :exerciseId AND s.id = j.participationId))
                      OR (link.target = TEMPLATE AND EXISTS (SELECT 1 FROM TemplateProgrammingExerciseParticipation t WHERE t.exercise.id = :exerciseId AND t.id = j.participationId)))))
            ORDER BY link.id
            """)
    List<TestRepositoryPushPageDTO.BuildDTO> findBuilds(@Param("exerciseId") long exerciseId, @Param("pushIds") List<Long> pushIds);
}
