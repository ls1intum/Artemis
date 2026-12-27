package de.tum.cit.aet.artemis.admin.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/** One entry per category, with an empty category for exercises that have none. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseStatisticsExerciseDTO(long id, String title, @Nullable ZonedDateTime releaseDate, ExerciseType type, int accuracyOfScores, @Nullable String category) {

    /** Convert the entity type returned by JPQL TYPE to its wire representation. */
    public CourseStatisticsExerciseDTO(long id, String title, @Nullable ZonedDateTime releaseDate, Class<? extends Exercise> type, int accuracyOfScores,
            @Nullable String category) {
        this(id, title, releaseDate, ExerciseType.getExerciseTypeFromClass(type), accuracyOfScores, category);
    }
}
