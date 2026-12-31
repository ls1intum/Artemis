package de.tum.cit.aet.artemis.fileupload.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentNote;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.AssessmentNoteRowDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.dto.AssessmentViewDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO representing a result / assessment of a file upload submission.
 *
 * @param id              the ID of the result
 * @param completionDate  the date and time when the assessment was completed
 * @param successful      whether the result is considered successful
 * @param score           the score achieved (in percent or points depending on context)
 * @param rated           whether the result is rated (counts for the final score)
 * @param assessmentType  the type of assessment (e.g. MANUAL, AUTOMATIC)
 * @param hasComplaint    whether a complaint has been filed for this result
 * @param correctionRound which correction round the result belongs to
 * @param assessmentNote  the assessment note associated with the result
 * @param assessor        the tutor/instructor who assessed the submission
 * @param feedbacks       the feedbacks generated for this result
 * @param submission      the submission context if requested
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadResultDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable ZonedDateTime completionDate, @Nullable Boolean successful,
        @Nullable Double score, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean rated, @Nullable AssessmentType assessmentType, @Nullable Integer correctionRound,
        @Nullable Boolean hasComplaint, @Nullable FileUploadAssessmentNoteDTO assessmentNote, @Nullable FileUploadUserDTO assessor, @Nullable List<FileUploadFeedbackDTO> feedbacks,
        @Nullable FileUploadSubmissionDTO submission) {

    /**
     * Factory method to map a {@link Result} entity to a nested {@link FileUploadResultDTO} (without including submission loop).
     *
     * @param result the result entity to map
     * @return the mapped DTO, or null if input was null
     */
    public static @Nullable FileUploadResultDTO ofNested(@Nullable Result result) {
        return of(result, false);
    }

    /**
     * Factory method to map a {@link Result} entity to a top-level {@link FileUploadResultDTO} (including the submission).
     *
     * @param result the result entity to map
     * @return the mapped DTO, or null if input was null
     */
    public static @Nullable FileUploadResultDTO ofTopLevel(@Nullable Result result) {
        return of(result, true);
    }

    /**
     * Maps a {@link Result} entity to {@link FileUploadResultDTO}.
     *
     * @param result            the result entity to map
     * @param includeSubmission whether to include the submission details
     * @return the mapped DTO, or null if input was null
     */
    private static @Nullable FileUploadResultDTO of(@Nullable Result result, boolean includeSubmission) {
        if (result == null) {
            return null;
        }

        List<FileUploadFeedbackDTO> feedbackDTOs = null;
        if (result.getFeedbacks() != null && Hibernate.isInitialized(result.getFeedbacks())) {
            feedbackDTOs = result.getFeedbacks().stream().filter(Objects::nonNull).map(FileUploadFeedbackDTO::of).toList();
        }

        User assessor = result.getAssessor();
        FileUploadUserDTO assessorDTO = assessor != null && Hibernate.isInitialized(assessor) ? FileUploadUserDTO.of(assessor) : null;
        AssessmentNote assessmentNote = result.getAssessmentNote();
        FileUploadAssessmentNoteDTO assessmentNoteDTO = FileUploadAssessmentNoteDTO.of(assessmentNote);

        FileUploadSubmissionDTO submissionDTO = null;
        Submission submission = result.getSubmission();
        if (includeSubmission && submission instanceof FileUploadSubmission fileUploadSubmission && Hibernate.isInitialized(fileUploadSubmission)) {
            submissionDTO = FileUploadSubmissionDTO.ofForTopLevelResult(fileUploadSubmission);
        }

        return new FileUploadResultDTO(result.getId(), result.getCompletionDate(), result.isSuccessful(), result.getScore(), result.isRated(), result.getAssessmentType(),
                result.getCorrectionRound(), result.hasComplaint(), assessmentNoteDTO, assessorDTO, feedbackDTOs, submissionDTO);
    }

    /**
     * Maps a selected result without its feedback.
     *
     * @param result the selected result
     * @return the result nested in its submission
     */
    static FileUploadResultDTO of(SubmissionResultRowDTO result) {
        return of(result, null, null, null);
    }

    /**
     * Maps a result with its stored feedback, nested in its submission.
     *
     * @param result the result as the viewer may see it
     * @return the result
     */
    static FileUploadResultDTO ofNested(ResultWithFeedbackDTO result) {
        return of(result, null);
    }

    /**
     * Maps a result with its stored feedback and its submission.
     *
     * @param view the result with its submission and participation as the viewer may see it
     * @return the result, without the submission if it is of another type
     */
    public static FileUploadResultDTO ofTopLevel(AssessmentViewDTO view) {
        SubmissionRowDTO submission = view.submission();
        return of(view.result(),
                submission.exerciseType() == ExerciseType.FILE_UPLOAD ? FileUploadSubmissionDTO.ofForTopLevelResult(submission, view.context().participation()) : null);
    }

    private static FileUploadResultDTO of(ResultWithFeedbackDTO result, @Nullable FileUploadSubmissionDTO submission) {
        AssessmentNoteRowDTO note = result.assessmentNote();
        var noteDTO = note == null ? null
                : new FileUploadAssessmentNoteDTO(note.id(), note.note(),
                        FileUploadUserDTO.of(note.creatorId(), note.creatorLogin(), note.creatorFirstName(), note.creatorLastName(), note.creatorImageUrl()));
        return of(result.result(), noteDTO, result.feedbacks().stream().map(FileUploadFeedbackDTO::of).toList(), submission);
    }

    private static FileUploadResultDTO of(SubmissionResultRowDTO result, @Nullable FileUploadAssessmentNoteDTO assessmentNote, @Nullable List<FileUploadFeedbackDTO> feedbacks,
            @Nullable FileUploadSubmissionDTO submission) {
        var assessor = FileUploadUserDTO.of(result.assessorId(), result.assessorLogin(), result.assessorFirstName(), result.assessorLastName(), result.assessorImageUrl());
        return new FileUploadResultDTO(result.id(), result.completionDate(), result.successful(), result.score(), result.rated(), result.assessmentType(), result.correctionRound(),
                result.hasComplaint(), assessmentNote, assessor, feedbacks, submission);
    }
}
