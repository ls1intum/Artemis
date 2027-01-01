package de.tum.cit.aet.artemis.programming.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithResultsRowDTO;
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
     * Maps a submission of the submission list.
     * <p>
     * The nested participation reports only the number of its submissions: the submission is the root of the response,
     * so re-emitting it there would only repeat the payload. Its exercise is left out too, because the dashboard already
     * holds the exercise.
     *
     * @param row             the submission with its participation and results
     * @param submissionCount the number of submissions of the participation, or {@code null} if it is not known
     * @return the submission as the assessment dashboard lists it
     */
    public static ProgrammingSubmissionForAssessmentDTO of(SubmissionWithResultsRowDTO row, @Nullable Integer submissionCount) {
        SubmissionRowDTO submission = row.submission();
        var participationDTO = ProgrammingExerciseStudentParticipationDTO.of(row.participation(), submissionCount, null);
        return new ProgrammingSubmissionForAssessmentDTO(submission.id(), SUBMISSION_EXERCISE_TYPE, submission.type(), submission.submitted(), submission.submissionDate(),
                submission.commitHash(), submission.buildFailed(), participationDTO, row.results().stream().map(ProgrammingAssessmentResultDTO::of).toList());
    }
}
