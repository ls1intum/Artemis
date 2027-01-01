package de.tum.cit.aet.artemis.exercise.dto.versioning;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The snapshot of an exercise version and the exercise it belongs to. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseVersionSnapshotDTO(long exerciseId, ExerciseSnapshotDTO snapshot) {
}
