package de.tum.cit.aet.artemis.hyperion.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The material lines one question of a course's quiz question pool tests, as the repository reads them.
 *
 * @param lectureUnitId the lecture unit the question was generated from
 * @param testedLines   the IDs of the lines the question tests, such as {@code p4.2}
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolTestedLinesDTO(long lectureUnitId, List<String> testedLines) {
}
