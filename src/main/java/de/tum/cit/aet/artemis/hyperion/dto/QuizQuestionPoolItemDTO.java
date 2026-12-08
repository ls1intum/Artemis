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
 * DTO describing one question of a course's quiz question pool: a question the filter accepted, in use or not, such as one an instructor
 * excluded. It goes only to editors and instructors, since it names who reviewed and who edited the question.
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
        @NotNull @Schema(description = "Whether an instructor excluded the question; a question that is not excluded is used, while the course uses only reviewed questions only once it is reviewed") QuizQuestionReviewState reviewState,
        @Schema(description = "When an instructor marked the question as reviewed, absent while it is not reviewed; excluding or editing the question removes the mark") @Nullable ZonedDateTime reviewedAt,
        @Schema(description = "Name of the instructor who marked the question as reviewed, absent while it is not reviewed and when the reviewer is unknown, as for an approval carried over from an earlier version or after the reviewer's account was deleted") @Nullable String reviewerName,
        @Schema(description = "Whether the question tests a line that describes a figure on a slide, which a language model wrote and reviewers should check against the slide") boolean onFigureDescription,
        @Valid @Schema(description = "The question") @Nullable GeneratedQuizQuestionDTO question,
        @Schema(description = "Model that generated the question") @Nullable String generatorModel,
        @Schema(description = "Model that judged the question") @Nullable String judgeModel, @NotNull @Schema(description = "When the item last changed") ZonedDateTime updatedAt,
        @Schema(description = "When the question was last edited, absent while the question is as generated and accepted; the question shown is the edited one") @Nullable ZonedDateTime editedAt,
        @Schema(description = "Name of the editor or instructor who saved the last edit, absent while the question is not edited and when the editor is unknown, as for an edit saved before editors were recorded or after the editor's account was deleted") @Nullable String editorName,
        @Schema(description = "Whether the question was written for an earlier version of its lecture unit's material: the material changed after an instructor edited it, and no edit was saved since, also when the edit was reverted") boolean materialChanged,
        @Schema(description = "Id of the lecture of the question's lecture unit") @Nullable Long lectureId,
        @Schema(description = "Title of the lecture of the question's lecture unit") @Nullable String lectureTitle,
        @NotNull @Schema(description = "The pages of the lecture unit's PDF that the question tests, from 1, ascending; absent for a text unit or a unit without a stored PDF") List<Integer> testedPages,
        @Schema(description = "The link of the lecture unit's stored PDF, present when the question tests pages of it") @Nullable String slidesLink,
        @Schema(description = "The version of the lecture unit's stored PDF, present when the question tests pages of it") @Nullable Integer slidesVersion,
        @NotNull @Schema(description = "The version of the item, which an edit names, so that the edit of a question that changed since it was loaded is refused") Long version) {
}
