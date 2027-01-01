package de.tum.cit.aet.artemis.assessment.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithResultsRowDTO;
import de.tum.cit.aet.artemis.exercise.service.ParticipationMapper;
import de.tum.cit.aet.artemis.exercise.service.SubmissionMapper;

/**
 * DTO containing {@link Result} information for the assessment (text) module.
 * This does not include large reference attributes in order to send minimal data to the client.
 * Lazy associations (submission, participation, feedbacks, assessor) are guarded with {@link Hibernate#isInitialized}
 * so uninitialized proxies map to null/empty.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ResultDTO(Long id, ZonedDateTime completionDate, Boolean successful, Double score, Boolean rated, SubmissionDTO submission, ParticipationDTO participation,
        List<FeedbackDTO> feedbacks, AssessmentType assessmentType, Integer correctionRound, Boolean hasComplaint, UserNameDTO assessor, AssessmentNoteDTO assessmentNote,
        Long exerciseId) implements Serializable {

    /**
     * Converts a Result into a ResultDTO.
     *
     * @param result to convert
     * @return the converted DTO, or null if the result is null
     */
    public static ResultDTO of(Result result) {
        if (result == null) {
            return null;
        }
        SubmissionDTO submissionDTO = null;
        ParticipationDTO participationDTO = null;
        if (Hibernate.isInitialized(result.getSubmission()) && result.getSubmission() != null) {
            submissionDTO = SubmissionMapper.of(result.getSubmission(), false, null, null);
            if (Hibernate.isInitialized(result.getSubmission().getParticipation())) {
                participationDTO = ParticipationMapper.of(result.getSubmission().getParticipation());
            }
        }
        List<FeedbackDTO> feedbackDTOs = null;
        if (Hibernate.isInitialized(result.getFeedbacks())) {
            feedbackDTOs = result.getFeedbacks().stream().map(FeedbackDTO::of).toList();
        }
        UserNameDTO assessorDTO = null;
        if (Hibernate.isInitialized(result.getAssessor())) {
            assessorDTO = UserNameDTO.of(result.getAssessor());
        }
        AssessmentNoteDTO assessmentNoteDTO = AssessmentNoteDTO.of(result.getAssessmentNote());
        // exerciseId is a non-null FK column on the result table (denormalized in #11459) that the entity payload always
        // carried. Clients echo loaded results back into entity-typed endpoints (example-submission save, manual
        // results), where the cascade merge writes the column back - without it on the wire the echo merges
        // exercise_id = 0 and dies on the foreign-key constraint.
        return new ResultDTO(result.getId(), result.getCompletionDate(), result.isSuccessful(), result.getScore(), result.isRated(), submissionDTO, participationDTO, feedbackDTOs,
                result.getAssessmentType(), result.getCorrectionRound(), result.hasComplaint(), assessorDTO, assessmentNoteDTO, result.getExerciseId());
    }

    /**
     * Maps the results of a listed submission. Each result repeats its submission and participation without their content.
     *
     * @param row                     the submission with its results
     * @param latestWithoutSubmission whether the latest result leaves out the submission and the participation
     * @return the results in the order of the submission
     */
    public static List<ResultDTO> of(SubmissionWithResultsRowDTO row, boolean latestWithoutSubmission) {
        SubmissionRowDTO submission = row.submission();
        ParticipationRowDTO participation = row.participation();
        var participationDTO = new ParticipationDTO(participation.id(), participation.testRun(), participation.type(), participation.initializationState(), null, null);
        var submissionDTO = submission.toSubmissionDTO(participationDTO);
        SubmissionResultRowDTO latestResult = row.results().isEmpty() ? null : row.results().getLast();
        return row.results().stream().map(result -> latestWithoutSubmission && result.equals(latestResult) ? of(result, null, null) : of(result, submissionDTO, participationDTO))
                .toList();
    }

    /**
     * Maps a result with its stored feedback.
     *
     * @param result        the result as the viewer may see it
     * @param submission    the submission of the result
     * @param participation the participation of the submission
     * @return the result with the nested submission and participation
     */
    public static ResultDTO of(ResultWithFeedbackDTO result, SubmissionDTO submission, ParticipationDTO participation) {
        AssessmentNoteRowDTO note = result.assessmentNote();
        return of(result.result(), submission, participation, result.feedbacks().stream().map(FeedbackDTO::of).toList(),
                note == null ? null : new AssessmentNoteDTO(note.id(), note.note()));
    }

    private static ResultDTO of(SubmissionResultRowDTO result, SubmissionDTO submission, ParticipationDTO participation) {
        return of(result, submission, participation, null, null);
    }

    private static ResultDTO of(SubmissionResultRowDTO result, SubmissionDTO submission, ParticipationDTO participation, @Nullable List<FeedbackDTO> feedbacks,
            @Nullable AssessmentNoteDTO assessmentNote) {
        return new ResultDTO(result.id(), result.completionDate(), result.successful(), result.score(), result.rated(), submission, participation, feedbacks,
                result.assessmentType(), result.correctionRound(), result.hasComplaint(), result.assessor(), assessmentNote, result.exerciseId());
    }
}
