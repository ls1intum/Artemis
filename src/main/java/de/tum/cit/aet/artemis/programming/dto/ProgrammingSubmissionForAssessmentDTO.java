package de.tum.cit.aet.artemis.programming.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;

/**
 * A programming submission as the assessment dashboard lists it. The submission a tutor opens for assessment is
 * {@link ProgrammingSubmissionForTutorAssessmentDTO}.
 * <p>
 * The results stay at the top level of the submission, where the assessment dashboard reads them:
 * the dashboard indexes {@code results[correctionRound]} positionally, so a slot that holds no result for the
 * requested round must survive as an explicit {@code null}. That is why this record uses the bare
 * {@code @JsonInclude()} — under {@code NON_EMPTY} an empty result list would vanish entirely instead of arriving as
 * {@code []}, and the positional {@code null} slots of the exam path would be dropped.
 *
 * @param id                     the submission id
 * @param submissionExerciseType the constant discriminator {@code "programming"}
 * @param type                   how the submission was created (manual, instructor, test, ...)
 * @param submitted              whether the submission was submitted
 * @param submissionDate         when the submission was created
 * @param commitHash             the git commit hash of the submission
 * @param buildFailed            whether the build for this submission failed
 * @param participation          the participation the submission belongs to
 * @param results                the results relevant for the requested correction round; entries may be {@code null}
 */
@JsonInclude()
public record ProgrammingSubmissionForAssessmentDTO(Long id, String submissionExerciseType, SubmissionType type, Boolean submitted, ZonedDateTime submissionDate, String commitHash,
        Boolean buildFailed, ProgrammingExerciseStudentParticipationDTO participation, List<ProgrammingAssessmentResultDTO> results) implements Serializable {

    /**
     * The constant Jackson subtype id of {@link ProgrammingSubmission}.
     */
    public static final String SUBMISSION_EXERCISE_TYPE = "programming";

    /**
     * Removes participant information and repository metadata while retaining assessment data.
     *
     * @return an anonymous submission response
     */
    public ProgrammingSubmissionForAssessmentDTO withoutParticipantInformation() {
        return new ProgrammingSubmissionForAssessmentDTO(id, submissionExerciseType, type, submitted, submissionDate, commitHash, buildFailed,
                participation == null ? null : participation.withoutParticipantInformation(), results);
    }

    /**
     * Converts a submission together with every result that is already loaded on it. Used where the endpoint does not
     * pick a specific correction round.
     *
     * @param submission      the submission to convert (may be {@code null})
     * @param submissionCount the number of submissions of the participation, or {@code null} if it is not known
     * @return the converted DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingSubmissionForAssessmentDTO ofWithLoadedResults(ProgrammingSubmission submission, @Nullable Integer submissionCount) {
        if (submission == null) {
            return null;
        }
        // Hibernate.isInitialized(null) is true, so the null check has to stand next to it.
        Collection<Result> results = submission.getResults() != null && Hibernate.isInitialized(submission.getResults()) ? submission.getResults() : null;
        return of(submission, submissionCount, results);
    }

    /**
     * Converts a submission together with the results that should be shown.
     * <p>
     * The nested participation reports only the number of its submissions: the submission is the root of the response,
     * so re-emitting it there would only repeat the payload. Its exercise is left out too, because the dashboard already
     * holds the exercise.
     *
     * @param submission      the submission to convert (may be {@code null})
     * @param submissionCount the number of submissions of the participation, or {@code null} if it is not known
     * @param results         the results to nest under the submission; null elements are skipped
     * @return the converted DTO, or {@code null} if the input was {@code null}
     */
    private static ProgrammingSubmissionForAssessmentDTO of(ProgrammingSubmission submission, @Nullable Integer submissionCount, Collection<Result> results) {
        if (submission == null) {
            return null;
        }
        ProgrammingExerciseStudentParticipationDTO participation = null;
        if (submission.getParticipation() instanceof ProgrammingExerciseStudentParticipation studentParticipation) {
            participation = ProgrammingExerciseStudentParticipationDTO.ofWithSubmissionCount(studentParticipation, submissionCount);
        }
        List<ProgrammingAssessmentResultDTO> resultDTOs = results == null ? null : results.stream().filter(Objects::nonNull).map(ProgrammingAssessmentResultDTO::of).toList();
        return new ProgrammingSubmissionForAssessmentDTO(submission.getId(), SUBMISSION_EXERCISE_TYPE, submission.getType(), submission.isSubmitted(),
                submission.getSubmissionDate(), submission.getCommitHash(), submission.isBuildFailed(), participation, resultDTOs);
    }
}
