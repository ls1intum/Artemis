package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;

/**
 * Spring Data JPA repository for the Participation entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SolutionProgrammingExerciseParticipationRepository extends ArtemisJpaRepository<SolutionProgrammingExerciseParticipation, Long> {

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
                LEFT JOIN FETCH TREAT(p.exercise AS ProgrammingExercise) e
                LEFT JOIN FETCH e.templateParticipations
            WHERE p.buildPlanId = :buildPlanId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findByBuildPlanIdWithResults(@Param("buildPlanId") String buildPlanId);

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findWithEagerResultsAndSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    default SolutionProgrammingExerciseParticipation findWithEagerResultsAndSubmissionsByProgrammingExerciseIdElseThrow(long exerciseId) {
        return getValueElseThrow(findWithEagerResultsAndSubmissionsByProgrammingExerciseId(exerciseId));
    }

    /**
     * The id of the solution participation of the exercise a project key identifies.
     *
     * <p>
     * Reads one column and loads no entity, for callers that only have to point at the participation, such as an access
     * log entry being attributed to a repository. The solution repository and the test repository of an exercise share
     * this participation, and the test repository has none of its own, which is why this resolves by project key rather
     * than by repository uri.
     *
     * @param projectKey the project key of the programming exercise
     * @return the id of the solution participation, or empty if the project key matches no exercise
     */
    @Query("""
            SELECT participation.id
            FROM SolutionProgrammingExerciseParticipation participation
                JOIN ProgrammingExercise exercise ON exercise.id = participation.exercise.id
            WHERE exercise.projectKey = :projectKey
            """)
    Optional<Long> findIdByProjectKey(@Param("projectKey") String projectKey);

    @Query("""
            SELECT participation.id
            FROM SolutionProgrammingExerciseParticipation participation
            WHERE participation.exercise.id = :exerciseId
            """)
    Optional<Long> findIdByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findWithEagerResultsAndFeedbacksAndSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findWithEagerSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT sp
            FROM SolutionProgrammingExerciseParticipation sp
                JOIN FETCH sp.exercise exercise
                LEFT JOIN FETCH sp.submissions s
            WHERE exercise.id IN :exerciseIds
                AND (
                    s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation.id = sp.id
                 )
                    OR s.id IS NULL
               )
            """)
    Set<SolutionProgrammingExerciseParticipation> findAllWithLatestSubmissionByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    default SolutionProgrammingExerciseParticipation findByProgrammingExerciseIdElseThrow(long programmingExerciseId) {
        return getValueElseThrow(findByProgrammingExerciseId(programmingExerciseId));
    }
}
