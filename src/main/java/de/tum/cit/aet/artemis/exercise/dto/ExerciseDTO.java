package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/**
 * A DTO representing an exercise.
 *
 * @param id   the id of the exercise
 * @param type the type of the exercise (programming, modeling, quiz, text, file-upload)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseDTO(long id, ExerciseType type) {

    /**
     * Converts an exercise to an exercise DTO.
     *
     * @param exercise the exercise to convert
     * @return the exercise DTO
     */
    public static ExerciseDTO of(Exercise exercise) {
        return new ExerciseDTO(exercise.getId(), exercise.getExerciseType());
    }

    /** Used by the queries, which select the entity class of the exercise. */
    public ExerciseDTO(long id, Class<? extends Exercise> exerciseClass) {
        this(id, ExerciseType.getExerciseTypeFromClass(exerciseClass));
    }
}
