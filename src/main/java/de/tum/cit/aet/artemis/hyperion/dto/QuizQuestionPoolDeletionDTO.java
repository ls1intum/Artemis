package de.tum.cit.aet.artemis.hyperion.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO reporting how many questions of the quiz question pool a bulk deletion removed: those the pool page lists. The failed, rejected, given-up
 * and pending items it removed with them are not counted.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "The result of deleting questions of the quiz question pool")
public record QuizQuestionPoolDeletionDTO(
        @Schema(description = "How many questions of the pool were deleted, those the pool page lists; the pending, rejected, failed and given-up items deleted with them are not counted", requiredMode = Schema.RequiredMode.REQUIRED) long deleted) {
}
