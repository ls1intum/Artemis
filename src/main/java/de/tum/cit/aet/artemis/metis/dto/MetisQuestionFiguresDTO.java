package de.tum.cit.aet.artemis.metis.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the dashboard shows of a question before its check is opened: the check it belongs to, the main question it follows up on (null for a main question), its
 * focus file and its score, without any text. A projection of {@code MetisQuestionRepository.findFiguresByExerciseId}; no endpoint returns it.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MetisQuestionFiguresDTO(long checkId, @Nullable Long parentQuestionId, @Nullable String focusFilePath, @Nullable Integer llmScore) {
}
