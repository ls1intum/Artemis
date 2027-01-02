package de.tum.cit.aet.artemis.exercise.dto.review;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Counts saved review threads without disclosing their content or any private generation history. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseReviewSummaryDTO(long exerciseId, long openThreads) {
}
