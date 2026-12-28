package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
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

    @Query("""
            SELECT DISTINCT ex
            FROM ExampleParticipation ex
                JOIN FETCH ex.submissions s
                LEFT JOIN FETCH s.results
            WHERE s.id = :submissionId
            """)
    Optional<ExampleParticipation> findWithResultsBySubmissionId(@Param("submissionId") long submissionId);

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

        // result.isExampleResult() can have 3 values: null, false, true. We return if it is not true
        if (result == null || !Boolean.TRUE.equals(result.isExampleResult())) {
            return Set.of();
        }

        return result.getFeedbacks();
    }

    default ExampleParticipation findByIdWithEagerResultAndFeedbackElseThrow(long exampleParticipationId) {
        return getValueElseThrow(findByIdWithResultsAndFeedback(exampleParticipationId), exampleParticipationId);
    }

    default ExampleParticipation findBySubmissionIdWithResultsElseThrow(long submissionId) {
        return getValueElseThrow(findWithResultsBySubmissionId(submissionId), submissionId);
    }

}
