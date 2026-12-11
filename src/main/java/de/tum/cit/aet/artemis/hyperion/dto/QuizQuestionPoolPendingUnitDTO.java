package de.tum.cit.aet.artemis.hyperion.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A lecture unit, language and question type of a course's quiz question pool that has pending items, with the place of the unit in the
 * course, as the repository reads them.
 *
 * @param lectureUnitId    the lecture unit
 * @param language         the language
 * @param questionType     the question type
 * @param lectureId        the unit's lecture
 * @param lectureStartDate the start date of the unit's lecture; {@code null} when the lecture has none
 * @param lectureUnitOrder the place of the unit within its lecture
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolPendingUnitDTO(long lectureUnitId, QuizQuestionGenerationLanguage language, QuizQuestionGenerationType questionType, long lectureId,
        @Nullable ZonedDateTime lectureStartDate, int lectureUnitOrder) {
}
