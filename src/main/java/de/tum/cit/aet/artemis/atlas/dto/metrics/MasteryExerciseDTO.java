package de.tum.cit.aet.artemis.atlas.dto.metrics;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MasteryExerciseDTO(long competencyId, long exerciseId, double maxPoints, DifficultyLevel difficulty, boolean programming, double weight, int accuracy) {
}
