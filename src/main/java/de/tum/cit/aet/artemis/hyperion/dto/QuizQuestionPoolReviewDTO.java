package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO carrying whether an instructor excludes one pool question the filter accepted.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "Whether an instructor excludes one quiz question pool item")
public record QuizQuestionPoolReviewDTO(
        @NotNull @Schema(description = "EXCLUDED to exclude the question from practice and quizzes, PENDING to use it again", implementation = String.class, allowableValues = {
                "PENDING", "EXCLUDED" }) QuizQuestionReviewState reviewState){
}
