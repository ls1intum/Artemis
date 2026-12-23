package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/** Exercise metadata for ordering the archive's score columns and converting percentages to points. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseScoreColumnDTO(long id, String title, double maxPoints, ExerciseType type) {

    /** Convert the entity type returned by JPQL TYPE to the exercise type used for sorting. */
    public CourseScoreColumnDTO(long id, String title, double maxPoints, Class<? extends Exercise> type) {
        this(id, title, maxPoints, ExerciseType.getExerciseTypeFromClass(type));
    }
}
