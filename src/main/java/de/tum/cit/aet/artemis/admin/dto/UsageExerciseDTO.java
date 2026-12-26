package de.tum.cit.aet.artemis.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/**
 * Exercise ID for the submission query and type for the semester breakdown.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UsageExerciseDTO(long exerciseId, ExerciseType exerciseType) {

    /** Converts the entity class returned by the HQL TYPE function to the public exercise type. */
    public UsageExerciseDTO(long exerciseId, Class<? extends Exercise> type) {
        this(exerciseId, ExerciseType.getExerciseTypeFromClass(type));
    }
}
