package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;

/**
 * The latest submission of one practice participation and its latest completed, grade-relevant result.
 * An existing result without a score is distinct from an outstanding build.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeExamSubmissionDTO(long attemptId, long participationId, long exerciseId, @Nullable Long submissionId, @Nullable SubmissionType type, boolean hasText,
        boolean hasFile, @Nullable String model, boolean hasExplanation, boolean dated, boolean submitted, boolean buildFailed, boolean completed, boolean rated,
        @Nullable Double score) {
}
