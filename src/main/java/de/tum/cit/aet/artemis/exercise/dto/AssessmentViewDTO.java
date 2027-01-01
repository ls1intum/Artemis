package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One result with the submission and participation it belongs to.
 *
 * @param context    the participation with its exercise
 * @param submission the submission
 * @param result     the result
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AssessmentViewDTO(ParticipationContextDTO context, SubmissionRowDTO submission, ResultWithFeedbackDTO result) {
}
