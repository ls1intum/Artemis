package de.tum.cit.aet.artemis.hyperion.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One competency that one pool item of a lecture unit assesses.
 *
 * @param itemId        the item
 * @param lectureUnitId the lecture unit of the item
 * @param competencyId  the competency
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolItemUnitCompetencyDTO(long itemId, long lectureUnitId, long competencyId) {
}
