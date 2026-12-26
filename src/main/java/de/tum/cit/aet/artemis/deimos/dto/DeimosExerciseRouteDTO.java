package de.tum.cit.aet.artemis.deimos.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Route segments for a reported exercise. Only exam exercises have an exam and exercise group. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DeimosExerciseRouteDTO(long exerciseId, @Nullable Long examId, @Nullable Long exerciseGroupId) {
}
