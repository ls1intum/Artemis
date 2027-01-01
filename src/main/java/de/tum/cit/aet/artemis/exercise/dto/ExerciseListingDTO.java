package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/** The fields that describe an exercise in a listing of the exercises of a course. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseListingDTO(long id, String title, ExerciseType type, double maxPoints, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime dueDate) {

    /** Maps the exercise class returned by the query to its public discriminator. */
    public ExerciseListingDTO(long id, String title, Class<?> type, double maxPoints, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime dueDate) {
        this(id, title, ExerciseType.getExerciseTypeFromClass(type), maxPoints, releaseDate, dueDate);
    }
}
