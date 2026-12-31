package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * @param prompt the instructor's current brief, which can still be shorter than the minimum for generation
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseBriefRequestDTO(@NotBlank @Size(max = 8000) @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String prompt) {
}
