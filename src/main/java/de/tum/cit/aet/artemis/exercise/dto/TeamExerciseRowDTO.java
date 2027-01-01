package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.BaseExercise;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/** A team exercise of a course, as the page of a team lists it. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TeamExerciseRowDTO(long id, ExerciseType type, @Nullable String title, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime dueDate) {

    /** Maps the columns of a query, which selects the class of the exercise. */
    public TeamExerciseRowDTO(long id, Class<? extends Exercise> type, String title, ZonedDateTime releaseDate, ZonedDateTime dueDate) {
        this(id, ExerciseType.getExerciseTypeFromClass(type), title, releaseDate, dueDate);
    }

    /**
     * @return whether students may see the exercise
     */
    public boolean isVisibleToStudents() {
        return BaseExercise.isReleased(releaseDate);
    }
}
