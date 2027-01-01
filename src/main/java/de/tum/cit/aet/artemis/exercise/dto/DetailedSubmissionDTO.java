package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A submission with its results, as the exercise details nest it under a participation and the participation
 * submissions list it.
 * <p>
 * {@code submissionExerciseType} is the Jackson discriminator of the {@code Submission} hierarchy, so it is always set.
 * The subtype components are set for the matching submission type only, and every scalar the entity serialized is
 * repeated. The lazy collections of the subtypes (text blocks, build log entries, submitted answers) are never fetched on
 * these routes, so the entity left them off the wire and this record does not carry them.
 *
 * @param id                     the id of the submission
 * @param submissionExerciseType the submission discriminator: {@code programming}, {@code modeling}, {@code quiz}, {@code text} or {@code file-upload}
 * @param submitted              whether the submission is submitted
 * @param type                   the submission type
 * @param submissionDate         when it was submitted
 * @param durationInMinutes      the minutes between the start of the participation and the submission
 * @param empty                  whether the submission is empty; the quiz submission never serialized it
 * @param results                the results, where the route fetched them
 * @param participation          the participation, on the participation submissions only
 * @param text                   the text, for text submissions
 * @param language               the detected language, for text submissions
 * @param model                  the model, for modeling submissions
 * @param explanationText        the explanation, for modeling submissions
 * @param filePath               the uploaded file, for file upload submissions
 * @param commitHash             the commit hash, for programming submissions
 * @param buildFailed            whether the build failed, for programming submissions
 * @param scoreInPoints          the score in points, for quiz submissions
 * @param quizBatch              the id of the batch, for quiz submissions
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DetailedSubmissionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {
        "programming", "modeling", "quiz", "text", "file-upload" }) String submissionExerciseType, @Nullable Boolean submitted, @Nullable SubmissionType type,
        @Nullable ZonedDateTime submissionDate, @Nullable Long durationInMinutes, @Nullable Boolean empty, @Nullable List<DetailedResultDTO> results,
        @Nullable DetailedParticipationDTO participation, @Nullable String text, @Nullable Language language, @Nullable String model, @Nullable String explanationText,
        @Nullable String filePath, @Nullable String commitHash, @Nullable Boolean buildFailed, @Nullable Double scoreInPoints, @Nullable Long quizBatch){

    /**
     * Maps a selected submission.
     *
     * @param row                the selected submission
     * @param initializationDate when the participation started
     * @param participation      the participation to repeat in the submission, or null to leave it out
     * @param results            the results to report
     * @return the submission as the participation details report it
     */
    public static DetailedSubmissionDTO of(SubmissionDetailRowDTO row, @Nullable ZonedDateTime initializationDate, @Nullable DetailedParticipationDTO participation,
            List<DetailedResultDTO> results) {
        SubmissionRowDTO submission = row.submission();
        return new DetailedSubmissionDTO(submission.id(), submission.exerciseType().getValue(), submission.submitted(), submission.type(), submission.submissionDate(),
                Submission.durationInMinutes(initializationDate, submission.submissionDate()), isEmpty(submission), results, participation, submission.text(),
                submission.language(), submission.model(), submission.explanationText(), submission.filePath(), submission.commitHash(), submission.buildFailed(),
                row.scoreInPoints(), row.quizBatch());
    }

    private static @Nullable Boolean isEmpty(SubmissionRowDTO submission) {
        ExerciseType type = submission.exerciseType();
        if (type == ExerciseType.QUIZ) {
            // the response of a quiz submission has no value for "empty"
            return null;
        }
        if (type == ExerciseType.TEXT) {
            return submission.text() == null || submission.text().isEmpty();
        }
        if (type == ExerciseType.MODELING) {
            return ModelingSubmission.isEmpty(submission.model(), submission.explanationText(), JsonObjectMapper.get());
        }
        return type == ExerciseType.FILE_UPLOAD && submission.filePath() == null;
    }
}
