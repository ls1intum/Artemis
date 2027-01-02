package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO carrying whether students may practice using a course's Smart Quizzes pool, and whether setup asks for it, which opens practice once the
 * first pool is complete rather than by hand.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "Whether students may practice using the quiz question pool of a course")
public record QuizQuestionPoolStudentPracticeDTO(@NotNull @Schema(description = "Whether students may practice using the pool") Boolean enabled,
        @Nullable @Schema(description = "Whether setup asks, which opens practice once the first pool is complete rather than by hand; false when absent") Boolean whenPoolComplete) {
}
