package de.tum.cit.aet.artemis.hyperion.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The question allocated to a practice session, without generation or staff metadata. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolPracticeDTO(long id, @Nullable GeneratedQuizQuestionDTO question) {
}
