package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionChecks;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO carrying one answer option of an instructor's edit of a pool question. Its lengths are bounded by the limits of
 * {@link HyperionQuizQuestionChecks}.
 *
 * @param text        the option's text
 * @param correct     whether the option is correct
 * @param explanation why the option is correct or wrong, or {@code null} for no explanation
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "One answer option of an instructor's edit of a quiz question pool item")
public record QuizQuestionPoolEditOptionDTO(@NotNull @Size(max = HyperionQuizQuestionChecks.MAX_OPTION_TEXT_LENGTH) @Schema(description = "Answer option text") String text,
        @Schema(description = "Whether this option is correct", requiredMode = Schema.RequiredMode.REQUIRED) boolean correct,
        @Size(max = Constants.MAX_QUIZ_EXPLANATION_LENGTH) @Schema(description = "Why the option is correct or wrong") @Nullable String explanation) {
}
