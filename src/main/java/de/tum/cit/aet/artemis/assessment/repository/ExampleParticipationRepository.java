package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ExampleSubmissionInfoDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardTutorDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the ExampleParticipation entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ExampleParticipationRepository extends ArtemisJpaRepository<ExampleParticipation, Long> {

    /**
     * An example appears once as soon as its submission has any result, including a draft.
     *
     * @param exerciseIds exercises displayed on the dashboard
     * @return example IDs and tutorial flags grouped by their exercise ID in the caller
     */
    @Query("""
            SELECT ex.exercise.id, ex.id, COALESCE(ex.usedForTutorial, FALSE)
            FROM ExampleParticipation ex
            WHERE ex.exercise.id IN :exerciseIds
                AND EXISTS (SELECT 1 FROM Result r WHERE r.submission.participation = ex)
            """)
    List<DashboardTutorDTO.ExampleRowDTO> findForAssessmentDashboard(@Param("exerciseIds") Set<Long> exerciseIds);

    Long countAllByExerciseId(long exerciseId);

    @Query("""
            SELECT DISTINCT ex
            FROM ExampleParticipation ex
                JOIN FETCH ex.submissions s
                LEFT JOIN FETCH s.results
            WHERE ex.exercise.id = :exerciseId
            """)
    Set<ExampleParticipation> findAllWithResultByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT ex
            FROM ExampleParticipation ex
                LEFT JOIN FETCH ex.tutorParticipations
                LEFT JOIN FETCH ex.submissions s
                LEFT JOIN FETCH s.results
            WHERE ex.id = :exampleParticipationId
            """)
    Optional<ExampleParticipation> findByIdWithResultsAndTutorParticipations(@Param("exampleParticipationId") long exampleParticipationId);

    @Query("""
            SELECT DISTINCT ex
            FROM ExampleParticipation ex
                LEFT JOIN FETCH ex.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks
            WHERE ex.id = :exampleParticipationId
            """)
    Optional<ExampleParticipation> findByIdWithResultsAndFeedback(@Param("exampleParticipationId") long exampleParticipationId);

    /**
     * Finds the submissions of an example.
     *
     * @param exampleParticipationId the id of the example
     * @return the ids of the submissions, empty if there is no such example
     */
    @Query("""
            SELECT s.id
            FROM ExampleParticipation ex
                JOIN ex.submissions s
            WHERE ex.id = :exampleParticipationId
            """)
    List<Long> findSubmissionIdsById(@Param("exampleParticipationId") long exampleParticipationId);

    /**
     * Deletes an example whose submissions are already deleted. The database deletes its details and its links to tutor participations ({@code ON DELETE CASCADE}).
     * Native, because the entity is stored in two tables and Hibernate would collect the ids in a temporary table first.
     *
     * @param exampleParticipationId the id of the example
     */
    @Transactional // ok because of delete
    @Modifying
    @Query(value = """
            DELETE FROM participation
            WHERE id = :exampleParticipationId
                AND discriminator = 'EP'
            """, nativeQuery = true)
    void deleteExampleParticipation(@Param("exampleParticipationId") long exampleParticipationId);

    /**
     * Reads the exercise and the tutorial flag of an example submission.
     *
     * @param submissionId the id of the submission
     * @return the values, or empty if no example has this submission
     */
    @Query("""
            SELECT ex.exercise.id, ex.usedForTutorial
            FROM ExampleParticipation ex
                JOIN ex.submissions s
            WHERE s.id = :submissionId
            """)
    Optional<ExampleSubmissionInfoDTO> findInfoBySubmissionId(@Param("submissionId") long submissionId);

    @EntityGraph(type = LOAD, attributePaths = { "submissions", "submissions.results", "submissions.results.feedbacks", "exercise", "exercise.gradingCriteria" })
    Optional<ExampleParticipation> findWithSubmissionResultExerciseGradingCriteriaById(long exampleParticipationId);

    /**
     * Given the id of an example submission, it returns the results of the linked submission, if any
     *
     * @param exampleParticipationId the id of the example submission we want to retrieve
     * @return set of feedback for an example submission
     */
    default Set<Feedback> getFeedbackForExampleSubmission(long exampleParticipationId) {
        var exampleParticipation = getValueElseThrow(findByIdWithResultsAndFeedback(exampleParticipationId), exampleParticipationId);
        var submission = exampleParticipation.getSubmission();

        if (submission == null) {
            return Set.of();
        }

        Result result = submission.getLatestResult();

        if (result == null) {
            return Set.of();
        }

        return result.getFeedbacks();
    }

    default ExampleParticipation findByIdWithEagerResultAndFeedbackElseThrow(long exampleParticipationId) {
        return getValueElseThrow(findByIdWithResultsAndFeedback(exampleParticipationId), exampleParticipationId);
    }

}
