package de.tum.cit.aet.artemis.hyperion.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;

/** Stored question data required to validate and save an edit or revert. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolEditSourceDTO(QuizQuestionPoolItemState state, @Nullable Boolean accepted, Long version, @Nullable GeneratedQuizQuestionDTO question,
        @Nullable GeneratedQuizQuestionDTO originalQuestion, @Nullable ZonedDateTime editedAt, boolean materialChanged, @Nullable List<String> testedLines) {
}
