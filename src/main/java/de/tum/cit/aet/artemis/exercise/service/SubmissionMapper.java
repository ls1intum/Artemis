package de.tum.cit.aet.artemis.exercise.service;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;

/** Maps persisted data to the records exchanged with clients and build agents. */
public final class SubmissionMapper {

    private SubmissionMapper() {
    }

    /**
     * Converts a Submission into a SubmissionDTO.
     *
     * @param submission              submission to convert
     * @param isProcessing            whether the agent is processing this submission
     * @param buildStartDate          start of the current build, if available
     * @param estimatedCompletionDate estimated end of the current build, if available
     * @return the converted DTO
     */
    public static SubmissionDTO of(Submission submission, boolean isProcessing, ZonedDateTime buildStartDate, ZonedDateTime estimatedCompletionDate) {
        return of(submission, null, isProcessing, buildStartDate, estimatedCompletionDate);
    }

    /**
     * Converts a Submission into a SubmissionDTO that also reports how many submissions its participation has.
     *
     * @param submission      submission to convert
     * @param submissionCount the number of submissions of the participation, or null if it is not known
     * @return the converted DTO
     */
    public static SubmissionDTO ofWithSubmissionCount(Submission submission, @Nullable Integer submissionCount) {
        return of(submission, submissionCount, false, null, null);
    }

    private static SubmissionDTO of(Submission submission, @Nullable Integer submissionCount, boolean isProcessing, ZonedDateTime buildStartDate,
            ZonedDateTime estimatedCompletionDate) {
        ParticipationDTO participation = ParticipationMapper.of(submission.getParticipation(), submissionCount);
        if (submission instanceof ProgrammingSubmission programmingSubmission) {
            // For programming submissions we need to extract additional information (e.g. the commit hash) and send it to the client
            return new SubmissionDTO(programmingSubmission.getId(), programmingSubmission.isSubmitted(), programmingSubmission.getType(),
                    programmingSubmission.isExampleSubmission(), programmingSubmission.getSubmissionDate(), programmingSubmission.getCommitHash(),
                    programmingSubmission.isBuildFailed(), participation, programmingSubmission.getSubmissionExerciseType(), isProcessing, buildStartDate, estimatedCompletionDate);
        }
        return new SubmissionDTO(submission.getId(), submission.isSubmitted(), submission.getType(), submission.isExampleSubmission(), submission.getSubmissionDate(), null, null,
                participation, submission.getSubmissionExerciseType(), false, null, null);
    }
}
