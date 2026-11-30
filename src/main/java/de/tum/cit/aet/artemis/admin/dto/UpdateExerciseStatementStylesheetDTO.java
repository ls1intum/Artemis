package de.tum.cit.aet.artemis.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The new stylesheet and the revision that the administrator began editing. An empty stylesheet clears all rules. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UpdateExerciseStatementStylesheetDTO(@NotNull @JsonInclude String css, @NotBlank String revision) {
}
