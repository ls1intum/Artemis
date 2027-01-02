package de.tum.cit.aet.artemis.hyperion.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;

/** Values needed to validate a review or exclusion before updating the row. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolReviewStatusDTO(QuizQuestionPoolItemState state, @Nullable Boolean accepted, QuizQuestionReviewState reviewState, boolean materialChanged,
        Long version) {
}
