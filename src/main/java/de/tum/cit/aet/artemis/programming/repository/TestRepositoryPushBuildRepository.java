package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TestRepositoryPushBuildRepository extends ArtemisJpaRepository<TestRepositoryPushBuild, Long> {

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild$TestPushBuildContext(link.push.id, link.submissionId)
            FROM TestRepositoryPushBuild link JOIN link.job j
            WHERE j.buildJobId = :jobId AND j.exerciseId = :exerciseId AND link.push.exercise.id = :exerciseId
            """)
    Optional<TestPushBuildContext> findContext(@Param("exerciseId") long exerciseId, @Param("jobId") String jobId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO$BuildDTO(
                link.id, link.push.id, link.target, link.requestedAt, j.buildStatus, j.retryCount, r.checkedOutTestsCommitHash, r.successful,
                CASE WHEN link.submissionId IS NOT NULL AND r.submission.id <> link.submissionId THEN true ELSE false END)
            FROM TestRepositoryPushBuild link
                LEFT JOIN link.job j
                LEFT JOIN j.result r
            WHERE link.push.exercise.id = :exerciseId AND link.push.id IN :pushIds
                AND (j IS NULL OR (j.exerciseId = :exerciseId AND j.repositoryType = link.target))
            ORDER BY link.id
            """)
    List<TestRepositoryPushPageDTO.BuildDTO> findBuilds(@Param("exerciseId") long exerciseId, @Param("pushIds") List<Long> pushIds);
}
