package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO carrying whether an instructor marks one pool question the filter accepted as reviewed, with the version of the question the instructor
 * reviewed.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "Whether an instructor marks one quiz question pool item as reviewed")
public record QuizQuestionPoolReviewedDTO(@NotNull @Schema(description = "true to mark the question as reviewed, false to remove the mark") Boolean reviewed,
        @NotNull @Schema(description = "The version of the item the instructor reviewed; marking a question that changed since, such as by an edit, is refused") Long version) {
}
