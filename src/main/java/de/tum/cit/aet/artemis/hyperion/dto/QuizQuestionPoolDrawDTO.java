package de.tum.cit.aet.artemis.hyperion.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;

/** Draw order and filter values, without loading every candidate’s question and original version. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolDrawDTO(long id, long lectureUnitId, QuizQuestionGenerationType questionType, QuizQuestionDifficulty difficulty, int selectionCount,
        @Nullable ZonedDateTime lastSelectedAt) {
}
