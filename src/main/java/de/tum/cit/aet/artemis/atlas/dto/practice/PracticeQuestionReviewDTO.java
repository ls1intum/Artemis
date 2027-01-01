package de.tum.cit.aet.artemis.atlas.dto.practice;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeQuestionReviewDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) PracticeQuestionDTO question, Double score, String submittedAnswer) {
}
