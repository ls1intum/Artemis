package de.tum.cit.aet.artemis.hyperion.dto;

import java.io.Serializable;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO describing one generated answer option.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "One generated answer option")
public record GeneratedQuizAnswerOptionDTO(@NotBlank @Size(min = 1, max = 2000) @Schema(description = "Answer option text") String text,
        @Schema(description = "Whether this option is correct", requiredMode = Schema.RequiredMode.REQUIRED) boolean correct,
        @Size(max = 2000) @Schema(description = "Optional hint") String hint, @Size(max = 2000) @Schema(description = "Optional explanation") String explanation)
        implements Serializable {
}
