package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;

/**
 * The columns of a submission with the content of every exercise type. The components of the other exercise types are null.
 *
 * @param id              the submission id
 * @param submitted       whether the student submitted
 * @param type            how the submission was triggered
 * @param submissionDate  when the submission was made
 * @param exerciseType    the type of the exercise, which is also the type of every submission of it
 * @param text            the submitted text, for text submissions
 * @param language        the language of the text, for text submissions
 * @param model           the submitted model, for modeling submissions
 * @param explanationText the explanation of the model, for modeling submissions
 * @param filePath        the uploaded file, for file upload submissions
 * @param commitHash      the submitted commit, for programming submissions
 * @param buildFailed     whether the build failed, for programming submissions
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionRowDTO(long id, boolean submitted, @Nullable SubmissionType type, @Nullable ZonedDateTime submissionDate, ExerciseType exerciseType, @Nullable String text,
        @Nullable Language language, @Nullable String model, @Nullable String explanationText, @Nullable String filePath, @Nullable String commitHash,
        @Nullable Boolean buildFailed) {

    /** Used by the queries, which select the entity class of the exercise. All columns are null if the query joins a submission that does not exist. */
    public SubmissionRowDTO(@Nullable Long id, @Nullable Boolean submitted, @Nullable SubmissionType type, @Nullable ZonedDateTime submissionDate,
            Class<? extends Exercise> exerciseClass, @Nullable String text, @Nullable Language language, @Nullable String model, @Nullable String explanationText,
            @Nullable String filePath, @Nullable String commitHash, @Nullable Boolean buildFailed) {
        this(id == null ? 0 : id, Boolean.TRUE.equals(submitted), type, submissionDate, ExerciseType.getExerciseTypeFromClass(exerciseClass), text, language, model,
                explanationText, filePath, commitHash, ExerciseType.getExerciseTypeFromClass(exerciseClass) == ExerciseType.PROGRAMMING ? Boolean.TRUE.equals(buildFailed) : null);
    }

    /**
     * @param participation the participation to nest
     * @return the submission as nested in results
     */
    public SubmissionDTO toSubmissionDTO(ParticipationDTO participation) {
        return new SubmissionDTO(id, submitted, type, submissionDate, commitHash, buildFailed, participation, exerciseType.getValue(), false, null, null);
    }
}
