package de.tum.cit.aet.artemis.text.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.Language;

/**
 * An example submission with its text and its latest result.
 *
 * @param exerciseId       the id of the exercise the example belongs to
 * @param usedForTutorial  whether tutors have to assess the example themselves, null if that was never decided
 * @param latestResultId   the id of the latest result, null without a result
 * @param textSubmissionId the id of the text submission, null if the submission is not a text submission
 * @param text             the submitted text
 * @param language         the language of the text
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TextExampleSubmissionDTO(long exerciseId, @Nullable Boolean usedForTutorial, @Nullable Long latestResultId, @Nullable Long textSubmissionId, @Nullable String text,
        @Nullable Language language) {
}
