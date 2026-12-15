package de.tum.cit.aet.artemis.hyperion.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the lecture units panel of a course's quiz question pool shows of the pool's record of one lecture unit, without the unit's
 * screening and figure descriptions.
 *
 * @param lectureUnitId the lecture unit
 * @param excluded      whether the unit is excluded from generation
 * @param lastBuiltAt   when a build last reconciled the unit, or {@code null} when none has
 * @param testablePages the slide pages that hold something to test, or {@code null} for a text and until a build numbered the slides
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolLectureUnitSummaryDTO(Long lectureUnitId, boolean excluded, @Nullable ZonedDateTime lastBuiltAt, @Nullable List<Integer> testablePages) {
}
