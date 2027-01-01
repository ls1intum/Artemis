package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A submission with all its columns, including those of quiz submissions.
 *
 * @param participationId the participation the submission belongs to
 * @param submission      the submission
 * @param scoreInPoints   the points, for quiz submissions
 * @param quizBatch       the batch of the quiz, for quiz submissions
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionDetailRowDTO(long participationId, SubmissionRowDTO submission, @Nullable Double scoreInPoints, @Nullable Long quizBatch) {
}
