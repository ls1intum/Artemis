package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;

/**
 * Spring Data JPA repository for the Participation entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TemplateProgrammingExerciseParticipationRepository extends ArtemisJpaRepository<TemplateProgrammingExerciseParticipation, Long> {

    @Query("""
            SELECT p
            FROM TemplateProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.exercise e
            WHERE p.buildPlanId = :buildPlanId
            """)
    Optional<TemplateProgrammingExerciseParticipation> findByBuildPlanIdWithResults(@Param("buildPlanId") String buildPlanId);

    @EntityGraph(type = LOAD, attributePaths = { "submissions" })
    Optional<TemplateProgrammingExerciseParticipation> findWithSubmissionsByRepositoryUri(String repositoryUri);

    default TemplateProgrammingExerciseParticipation findWithSubmissionsByRepositoryUriElseThrow(String repositoryUri) {
        return getValueElseThrow(findWithSubmissionsByRepositoryUri(repositoryUri));
    }

    /**
     * The id of the template participation a repository uri belongs to.
     *
     * <p>
     * Reads one column and loads no entity, for callers that only have to point at the participation, such as an access
     * log entry being attributed to a repository.
     *
     * @param repositoryUri the uri of the repository, without the git service suffix
     * @return the id of the participation, or empty if no repository has that uri
     */
    @Query("""
            SELECT participation.id
            FROM TemplateProgrammingExerciseParticipation participation
            WHERE participation.repositoryUri = :repositoryUri
            """)
    Optional<Long> findIdByRepositoryUri(@Param("repositoryUri") String repositoryUri);

    @Query("""
            SELECT p
            FROM TemplateProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<TemplateProgrammingExerciseParticipation> findWithEagerResultsAndFeedbacksAndSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT tp
            FROM TemplateProgrammingExerciseParticipation tp
                JOIN FETCH tp.exercise exercise
                LEFT JOIN FETCH tp.submissions s
            WHERE exercise.id IN :exerciseIds
                AND (
                    s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation.id = tp.id
                  )
                    OR s.id IS NULL
                )
            """)
    Set<TemplateProgrammingExerciseParticipation> findAllWithLatestSubmissionByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT p
            FROM TemplateProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<TemplateProgrammingExerciseParticipation> findWithEagerSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT p
            FROM TemplateProgrammingExerciseParticipation p
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<TemplateProgrammingExerciseParticipation> findByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    default TemplateProgrammingExerciseParticipation findByProgrammingExerciseIdElseThrow(long programmingExerciseId) {
        return getValueElseThrow(findByProgrammingExerciseId(programmingExerciseId));
    }
}
