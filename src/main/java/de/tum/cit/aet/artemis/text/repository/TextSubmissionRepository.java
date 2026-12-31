package de.tum.cit.aet.artemis.text.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.Optional;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.dto.TextExampleSubmissionDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionRowDTO;

/**
 * Spring Data JPA repository for the TextSubmission entity.
 */
@Conditional(TextEnabled.class)
@Lazy
@Repository
public interface TextSubmissionRepository extends ArtemisJpaRepository<TextSubmission, Long> {

    boolean existsByIdAndParticipationId(long submissionId, long participationId);

    /**
     * Reads an example submission with its text and its latest result.
     *
     * @param submissionId the id of the submission
     * @return the example, or empty if no example has this submission
     */
    @Query("""
            SELECT example.exercise.id, example.usedForTutorial, (SELECT MAX(result.id) FROM Result result WHERE result.submission.id = submission.id),
                textSubmission.id, textSubmission.text, textSubmission.language
            FROM ExampleParticipation example
                JOIN example.submissions submission
                LEFT JOIN TextSubmission textSubmission ON textSubmission.id = submission.id
            WHERE submission.id = :submissionId
            """)
    Optional<TextExampleSubmissionDTO> findExampleBySubmissionId(@Param("submissionId") long submissionId);

    /**
     * Writes the client-editable fields of an existing text submission by id, provided it belongs to the given participation and has no result.
     * The id comes from the client, so the participation predicate keeps the update scoped to the caller's own participation. The result predicate prevents an assessment
     * created concurrently with an autosave from being overwritten.
     * <p>
     * Prefer this over {@code save} on the autosave path: the submission is detached there (no transaction spans the load
     * and the save), so Spring Data routes it through {@code merge}, which reads the row back - along with its
     * participation, exercise, exercise group, exam and course through eager associations - before writing it.
     *
     * @param submissionId    the id of the submission to update
     * @param participationId the participation the submission must belong to
     * @param text            the submitted text
     * @param language        the language of the submitted text
     * @param submitted       whether the submission counts as submitted
     * @param submissionDate  when the submission was saved
     * @param type            how the submission was created
     * @return the number of updated submissions
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE TextSubmission submission
            SET submission.text = :text,
                submission.language = :language,
                submission.submitted = :submitted,
                submission.submissionDate = :submissionDate,
                submission.type = :type
            WHERE submission.id = :submissionId
                AND submission.participation.id = :participationId
                AND NOT EXISTS (
                    SELECT result.id
                    FROM Result result
                    WHERE result.submission.id = submission.id
                )
            """)
    int updateExistingSubmission(@Param("submissionId") long submissionId, @Param("participationId") long participationId, @Param("text") String text,
            @Param("language") Language language, @Param("submitted") boolean submitted, @Param("submissionDate") ZonedDateTime submissionDate, @Param("type") SubmissionType type);

    @EntityGraph(type = LOAD, attributePaths = { "results.feedbacks", "results.assessor", "participation.exercise" })
    Optional<TextSubmission> findWithEagerParticipationExerciseResultAssessorById(long submissionId);

    @EntityGraph(type = LOAD, attributePaths = { "results.feedbacks", "results.assessor", "results.assessmentNote", "participation.exercise" })
    Optional<TextSubmission> findWithEagerParticipationExerciseResultAssessorAssessmentNoteById(long submissionId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.text.dto.TextSubmissionRowDTO(s.id, s.text, s.language, s.submitted, s.submissionDate, s.type)
            FROM TextSubmission s
            WHERE s.id = :submissionId
            """)
    Optional<TextSubmissionRowDTO> findRowById(@Param("submissionId") long submissionId);

    default TextSubmissionRowDTO findRowByIdElseThrow(long submissionId) {
        return getArbitraryValueElseThrow(findRowById(submissionId), Long.toString(submissionId));
    }

    /**
     * @param submissionId the submission id we are interested in
     * @return the submission with its feedback and assessor
     */
    @EntityGraph(type = LOAD, attributePaths = { "results.assessor", "results.feedbacks", "blocks" })
    Optional<TextSubmission> findWithEagerResultsAndFeedbackAndTextBlocksById(long submissionId);

    @EntityGraph(type = LOAD, attributePaths = { "results.assessor", "blocks", "results.feedbacks" })
    Optional<TextSubmission> findWithEagerResultAndTextBlocksAndFeedbackByResults_Id(long resultId);

    @NonNull
    default TextSubmission getTextSubmissionWithResultAndTextBlocksAndFeedbackByResultIdElseThrow(long resultId) {
        return getValueElseThrow(findWithEagerResultAndTextBlocksAndFeedbackByResults_Id(resultId));
    }

    @NonNull
    default TextSubmission findByIdWithParticipationExerciseResultAssessorAssessmentNoteElseThrow(long submissionId) {
        return getValueElseThrow(findWithEagerParticipationExerciseResultAssessorAssessmentNoteById(submissionId), submissionId);
    }

    default TextSubmission findByIdWithEagerResultsAndFeedbackAndTextBlocksElseThrow(long submissionId) {
        return getValueElseThrow(findWithEagerResultsAndFeedbackAndTextBlocksById(submissionId), submissionId);
    }
}
