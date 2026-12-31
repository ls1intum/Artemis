package de.tum.cit.aet.artemis.fileupload.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithResultsRowDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO representing a file upload submission.
 *
 * @param id                     the ID of the submission
 * @param submitted              whether the submission has been submitted (true) or is a draft (false)
 * @param type                   the type of the submission (e.g. MANUAL, TIMEOUT)
 * @param submissionDate         the date and time when the submission was submitted or saved
 * @param durationInMinutes      the duration in minutes spent on the submission
 * @param submissionExerciseType the type of the exercise (should be file-upload)
 * @param filePath               the path to the uploaded file on the server
 * @param participation          the participation this submission belongs to
 * @param results                the list of results/assessments for this submission
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadSubmissionDTO(Long id, @Nullable Boolean submitted, @Nullable SubmissionType type, @Nullable ZonedDateTime submissionDate, @Nullable Long durationInMinutes,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String submissionExerciseType, @Nullable String filePath, @Nullable FileUploadParticipationDTO participation,
        @Nullable List<FileUploadResultDTO> results) {

    /**
     * Factory method to map a {@link FileUploadSubmission} to a DTO after a successful submission.
     *
     * @param submission the file upload submission entity to map
     * @param isOwner    whether the current user owns the participation
     * @return the mapped DTO, or null if the input was null
     */
    public static @Nullable FileUploadSubmissionDTO ofAfterSubmit(@Nullable FileUploadSubmission submission, @Nullable Boolean isOwner) {
        return of(submission, true, false, true, isOwner, null, null, null, true);
    }

    /**
     * Maps a submission of a submission list. The list does not report the exercise.
     *
     * @param row                the submission with its participation and results
     * @param includeParticipant whether to include participant names and identifiers
     * @return the submission as the list reports it
     */
    public static FileUploadSubmissionDTO ofForList(SubmissionWithResultsRowDTO row, boolean includeParticipant) {
        SubmissionRowDTO submission = row.submission();
        ParticipationRowDTO participation = row.participation();
        return of(submission, participation, FileUploadParticipationDTO.of(participation, includeParticipant, null, null),
                row.results().stream().map(FileUploadResultDTO::of).toList());
    }

    private static FileUploadSubmissionDTO of(SubmissionRowDTO submission, ParticipationRowDTO participation, FileUploadParticipationDTO participationDTO,
            @Nullable List<FileUploadResultDTO> results) {
        return new FileUploadSubmissionDTO(submission.id(), submission.submitted(), submission.type(), submission.submissionDate(),
                Submission.durationInMinutes(participation.initializationDate(), submission.submissionDate()), submission.exerciseType().getValue(), submission.filePath(),
                participationDTO, results);
    }

    /**
     * Factory method to map a {@link FileUploadSubmission} to a DTO for assessment purposes with permission flags.
     *
     * @param submission          the file upload submission entity to map
     * @param isAtLeastTutor      whether the current user has at least tutor privileges for the exercise
     * @param isAtLeastEditor     whether the current user has at least editor privileges for the exercise
     * @param isAtLeastInstructor whether the current user has at least instructor privileges for the exercise
     * @return the mapped DTO, or null if the input was null
     */
    public static @Nullable FileUploadSubmissionDTO ofForAssessment(@Nullable FileUploadSubmission submission, @Nullable Boolean isAtLeastTutor, @Nullable Boolean isAtLeastEditor,
            @Nullable Boolean isAtLeastInstructor) {
        return of(submission, true, true, true, null, isAtLeastTutor, isAtLeastEditor, isAtLeastInstructor, true);
    }

    /**
     * Maps the submission of the file upload editor with ownership and permission flags.
     *
     * @param submission          the submission with the results the viewer may see, or null if there is none yet
     * @param context             the participation with its exercise as the viewer may see it
     * @param isOwner             whether the current user owns the participation
     * @param isAtLeastTutor      whether the current user has at least tutor privileges for the exercise
     * @param isAtLeastEditor     whether the current user has at least editor privileges for the exercise
     * @param isAtLeastInstructor whether the current user has at least instructor privileges for the exercise
     * @param includeParticipant  whether participant names and identifiers may be mapped
     * @return the submission with its participation
     */
    public static FileUploadSubmissionDTO ofForEditor(@Nullable SubmissionWithFeedbackDTO submission, ParticipationContextDTO context, boolean isOwner, boolean isAtLeastTutor,
            boolean isAtLeastEditor, boolean isAtLeastInstructor, boolean includeParticipant) {
        var exerciseDTO = FileUploadExerciseContextDTO.of(context.exercise(), isAtLeastTutor, isAtLeastEditor, isAtLeastInstructor);
        var participationDTO = FileUploadParticipationDTO.of(context.participation(), includeParticipant, isOwner, exerciseDTO);
        if (submission == null) {
            return new FileUploadSubmissionDTO(null, false, null, null, null, ExerciseType.FILE_UPLOAD.getValue(), null, participationDTO, null);
        }
        return of(submission.submission(), context.participation(), participationDTO, submission.results().stream().map(FileUploadResultDTO::ofNested).toList());
    }

    /**
     * Maps a submission nested in a result that was read as a projection.
     *
     * @param submission    the submission
     * @param participation the participation of the submission
     * @return the submission without its results and exercise
     */
    static FileUploadSubmissionDTO ofForTopLevelResult(SubmissionRowDTO submission, ParticipationRowDTO participation) {
        return of(submission, participation, FileUploadParticipationDTO.of(participation, true, null, null), null);
    }

    /**
     * Package-private factory method to map a {@link FileUploadSubmission} nested within a top-level result.
     *
     * @param submission the file upload submission entity to map
     * @return the mapped DTO, or null if the input was null
     */
    static @Nullable FileUploadSubmissionDTO ofForTopLevelResult(@Nullable FileUploadSubmission submission) {
        return of(submission, true, false, false, null, null, null, null, true);
    }

    /**
     * Internal mapping method to convert a {@link FileUploadSubmission} to {@link FileUploadSubmissionDTO}.
     *
     * @param submission           the submission entity
     * @param includeParticipation whether to map the participation
     * @param includeExercise      whether to map the exercise details inside the participation
     * @param includeResults       whether to map the submission results
     * @param isOwner              whether the current user owns the participation
     * @param isAtLeastTutor       whether the current user has at least tutor privileges for the exercise
     * @param isAtLeastEditor      whether the current user has at least editor privileges for the exercise
     * @param isAtLeastInstructor  whether the current user has at least instructor privileges for the exercise
     * @param includeParticipant   whether participant names and identifiers may be mapped
     * @return the mapped DTO, or null if the input was null
     */
    private static @Nullable FileUploadSubmissionDTO of(@Nullable FileUploadSubmission submission, boolean includeParticipation, boolean includeExercise, boolean includeResults,
            @Nullable Boolean isOwner, @Nullable Boolean isAtLeastTutor, @Nullable Boolean isAtLeastEditor, @Nullable Boolean isAtLeastInstructor, boolean includeParticipant) {
        if (submission == null) {
            return null;
        }

        FileUploadParticipationDTO participationDTO = null;
        Participation participation = submission.getParticipation();
        if (includeParticipation && participation != null && Hibernate.isInitialized(participation)) {
            participationDTO = FileUploadParticipationDTO.of(participation, includeExercise, isOwner, isAtLeastTutor, isAtLeastEditor, isAtLeastInstructor, includeParticipant);
        }

        List<FileUploadResultDTO> resultDTOs = null;
        if (includeResults && submission.getResults() != null && Hibernate.isInitialized(submission.getResults())) {
            resultDTOs = submission.getResults().stream().filter(Objects::nonNull).map(FileUploadResultDTO::ofNested).toList();
        }

        return new FileUploadSubmissionDTO(submission.getId(), submission.isSubmitted(), submission.getType(), submission.getSubmissionDate(), submission.getDurationInMinutes(),
                submission.getSubmissionExerciseType(), submission.getFilePath(), participationDTO, resultDTOs);
    }
}
