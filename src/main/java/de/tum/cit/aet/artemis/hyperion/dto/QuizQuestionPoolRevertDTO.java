package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO carrying the version of an edited pool question that an instructor confirmed to revert to the question as generated.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "The version of an edited quiz question pool item to revert")
public record QuizQuestionPoolRevertDTO(
        @NotNull @Schema(description = "The version of the item the instructor confirmed to revert; reverting a question that changed since, such as by a second edit, is refused") Long version) {
}
