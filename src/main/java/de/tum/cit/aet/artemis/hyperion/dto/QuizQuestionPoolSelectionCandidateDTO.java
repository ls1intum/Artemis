package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO naming one question a draw may take from a course's quiz question pool, under one competency it counts for: a question the filter
 * accepted that no instructor excluded and, while the course uses only reviewed questions, that an instructor marked as reviewed. A question that counts for several competencies
 * has one candidate per competency, so a count over
 * several competencies takes each question once by its id.
 *
 * @param questionId    the id of the question
 * @param competencyId  a competency the question counts for
 * @param lectureUnitId the lecture unit of the question
 * @param questionType  the question type of the question
 * @param difficulty    the difficulty of the question
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "A question a draw may take from the quiz question pool, under one competency it counts for")
public record QuizQuestionPoolSelectionCandidateDTO(@Schema(description = "Id of the question") long questionId, @Schema(description = "Id of the competency") long competencyId,
        @Schema(description = "Id of the lecture unit") long lectureUnitId, @NotNull @Schema(description = "Question type") QuizQuestionGenerationType questionType,
        @NotNull @Schema(description = "Difficulty") QuizQuestionDifficulty difficulty) {
}
