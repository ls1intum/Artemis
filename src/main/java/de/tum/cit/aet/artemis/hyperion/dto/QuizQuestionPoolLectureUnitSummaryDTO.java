package de.tum.cit.aet.artemis.hyperion.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the lecture units panel and the plan of a course's quiz question pool read of the pool's record of one lecture unit, without the unit's
 * screening and figure descriptions.
 *
 * @param lectureUnitId the lecture unit
 * @param excluded      whether the unit is excluded from generation
 * @param slideCount    the slides of the unit's material as last counted, or {@code null} when no count is stored
 * @param testablePages the slide pages that hold something to test, or {@code null} for a text and until a build numbered the slides
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolLectureUnitSummaryDTO(Long lectureUnitId, boolean excluded, @Nullable Integer slideCount, @Nullable List<Integer> testablePages) {
}
