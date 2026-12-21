package de.tum.cit.aet.artemis.hyperion.dto;

import java.time.ZonedDateTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO describing one question of a course's quiz question pool: a question the filter accepted, in use or excluded by an instructor.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "One question of a course's quiz question pool, which the filter accepted")
public record QuizQuestionPoolItemDTO(@NotNull @Schema(description = "Id of the pool item") Long id,
        @NotNull @Schema(description = "The competencies the question assesses") List<QuizQuestionPoolCompetencyDTO> competencies,
        @NotNull @Schema(description = "Id of the lecture unit the question is grounded in") Long lectureUnitId,
        @Schema(description = "Name of the lecture unit the question is grounded in") @Nullable String lectureUnitName,
        @NotNull @Schema(description = "Language of the question") QuizQuestionGenerationLanguage language,
        @NotNull @Schema(description = "Type of the question") QuizQuestionGenerationType questionType,
        @NotNull @Schema(description = "Difficulty band of the question") QuizQuestionDifficulty difficulty,
        @NotNull @Schema(description = "Whether an instructor excluded the question; a question that is not excluded is used", implementation = String.class, allowableValues = {
                "PENDING", "EXCLUDED" }) QuizQuestionReviewState reviewState,
        @Schema(description = "Whether the question tests a line that describes a figure on a slide, which a language model wrote and reviewers should check against the slide") boolean onFigureDescription,
        @Valid @Schema(description = "The question") @Nullable GeneratedQuizQuestionDTO question,
        @Schema(description = "Model that generated the question") @Nullable String generatorModel,
        @Schema(description = "Model that judged the question") @Nullable String judgeModel, @NotNull @Schema(description = "When the item last changed") ZonedDateTime updatedAt){
}
