package de.tum.cit.aet.artemis.assessment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The latest visible result of a participation with one of its rows of the feedback table. A result without such feedback has one row whose feedback item has no id.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LatestVisibleResultRowDTO(LatestVisibleResultDTO result, StoredFeedbackDTO feedback) {
}
