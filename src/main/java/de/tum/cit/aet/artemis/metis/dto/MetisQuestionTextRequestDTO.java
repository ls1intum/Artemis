package de.tum.cit.aet.artemis.metis.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.metis.domain.MetisQuestion;

/**
 * The new text of a main question, written by an editor during the review of the generated questions.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MetisQuestionTextRequestDTO(@NotBlank @Size(min = 1, max = MetisQuestion.MAX_QUESTION_TEXT_LENGTH) String questionText) {
}
