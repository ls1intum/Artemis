package de.tum.cit.aet.artemis.hyperion.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One competency that one pool item assesses.
 *
 * @param itemId       the item
 * @param competencyId the competency
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolItemCompetencyDTO(long itemId, long competencyId) {
}
