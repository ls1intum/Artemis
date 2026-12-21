package de.tum.cit.aet.artemis.hyperion.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionChecks;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO carrying an instructor's edit of one pool question. The question keeps its type, so the edit names none. Its lengths and its number of
 * options are bounded by the limits of {@link HyperionQuizQuestionChecks}, which then judge the edited question, including the exact number of
 * options its type needs.
 *
 * @param title        the question's title
 * @param questionText the question's text in Markdown
 * @param options      the answer options in the order the question shows them
 * @param explanation  the explanation of the question, or {@code null} for none
 * @param version      the version of the item the edit was made on, as the item named it
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "An instructor's edit of one quiz question pool item; the question keeps its type")
public record QuizQuestionPoolEditDTO(@NotNull @Size(max = HyperionQuizQuestionChecks.MAX_QUESTION_TITLE_LENGTH) @Schema(description = "Question title") String title,
        @NotNull @Size(max = HyperionQuizQuestionChecks.MAX_QUESTION_TEXT_LENGTH) @Schema(description = "Question text in Markdown") String questionText,
        @NotNull @Size(max = HyperionQuizQuestionChecks.OPTION_COUNT) @Schema(description = "The answer options in the order the question shows them") List<@NotNull @Valid QuizQuestionPoolEditOptionDTO> options,
        @Size(max = Constants.MAX_QUIZ_EXPLANATION_LENGTH) @Schema(description = "Explanation of the question") @Nullable String explanation,
        @NotNull @Schema(description = "The version of the item the edit was made on, as the item named it; the edit is refused when the item changed since") Long version) {
}
