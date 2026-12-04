package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/** Requested state of a single course-level Smart Quizzes switch. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolToggleDTO(@NotNull @Schema(description = "Whether to enable this setting for the course") Boolean enabled) {
}
