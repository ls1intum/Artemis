package de.tum.cit.aet.artemis.metis.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One main question in a row of the results dashboard: the file it is about and the score of its first answer, or no score while that answer is missing or not
 * rated. The texts of the question and the answer come with the questions of the check.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MetisRatingDTO(@Nullable String focusFilePath, @Nullable Integer llmScore) {
}
