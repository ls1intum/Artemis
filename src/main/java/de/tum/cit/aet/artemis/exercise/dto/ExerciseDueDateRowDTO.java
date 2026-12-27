package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/** One exercise and an optional category for the lecture PDF date picker. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseDueDateRowDTO(long id, ExerciseType exerciseType, String title, ZonedDateTime dueDate, @Nullable String category) {

    /** Maps the exercise class returned by the query to its public discriminator. */
    public ExerciseDueDateRowDTO(long id, Class<?> exerciseType, String title, ZonedDateTime dueDate, @Nullable String category) {
        this(id, ExerciseType.getExerciseTypeFromClass(exerciseType), title, dueDate, category);
    }
}
