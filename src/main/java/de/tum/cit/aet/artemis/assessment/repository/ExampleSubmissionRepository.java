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

import de.tum.cit.aet.artemis.assessment.domain.ExampleSubmission;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardTutorDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the ExampleSubmission entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ExampleSubmissionRepository extends ArtemisJpaRepository<ExampleSubmission, Long> {

    /**
     * An example appears once as soon as its submission has any result, including a draft.
     *
     * @param exerciseIds exercises displayed on the dashboard
     * @return example IDs and tutorial flags grouped by their exercise ID in the caller
     */
    @Query("""
            SELECT ex.exercise.id, ex.id, COALESCE(ex.usedForTutorial, FALSE)
            FROM ExampleSubmission ex
            WHERE ex.exercise.id IN :exerciseIds
                AND EXISTS (SELECT 1 FROM Result r WHERE r.submission = ex.submission)
            """)
    List<DashboardTutorDTO.ExampleRowDTO> findForAssessmentDashboard(@Param("exerciseIds") Set<Long> exerciseIds);

    Long countAllByExerciseId(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "submission", "submission.results" })
    Set<ExampleSubmission> findAllWithResultByExerciseId(long exerciseId);

    @Query("""
            SELECT DISTINCT exampleSubmission
            FROM ExampleSubmission exampleSubmission
                LEFT JOIN FETCH exampleSubmission.tutorParticipations
                LEFT JOIN FETCH exampleSubmission.submission s
                LEFT JOIN FETCH s.results r
            WHERE exampleSubmission.id = :exampleSubmissionId
            """)
    Optional<ExampleSubmission> findByIdWithResultsAndTutorParticipations(@Param("exampleSubmissionId") long exampleSubmissionId);

    @Query("""
            SELECT DISTINCT exampleSubmission
            FROM ExampleSubmission exampleSubmission
                LEFT JOIN FETCH exampleSubmission.submission s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks
            WHERE exampleSubmission.id = :exampleSubmissionId
            """)
    Optional<ExampleSubmission> findByIdWithResultsAndFeedback(@Param("exampleSubmissionId") long exampleSubmissionId);

    @EntityGraph(type = LOAD, attributePaths = { "submission", "submission.results" })
    Optional<ExampleSubmission> findWithResultsBySubmissionId(long submissionId);

    @EntityGraph(type = LOAD, attributePaths = { "submission", "submission.results", "submission.results.feedbacks", "exercise", "exercise.gradingCriteria" })
    Optional<ExampleSubmission> findWithSubmissionResultExerciseGradingCriteriaById(long exampleSubmissionId);

    /**
     * Given the id of an example submission, it returns the results of the linked submission, if any
     *
     * @param exampleSubmissionId the id of the example submission we want to retrieve
     * @return set of feedback for an example submission
     */
    default Set<Feedback> getFeedbackForExampleSubmission(long exampleSubmissionId) {
        var exampleSubmission = getValueElseThrow(findByIdWithResultsAndFeedback(exampleSubmissionId), exampleSubmissionId);
        var submission = exampleSubmission.getSubmission();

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

    default ExampleSubmission findByIdWithEagerResultAndFeedbackElseThrow(long exampleSubmissionId) {
        return getValueElseThrow(findByIdWithResultsAndFeedback(exampleSubmissionId), exampleSubmissionId);
    }

    default ExampleSubmission findBySubmissionIdWithResultsElseThrow(long submissionId) {
        return getValueElseThrow(findWithResultsBySubmissionId(submissionId), submissionId);
    }

}
