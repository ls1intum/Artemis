package de.tum.cit.aet.artemis.metis.dto;

import java.util.List;
import java.util.Map;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.metis.domain.MetisCheckStatus;

/**
 * One page of the review of an exercise. The counts and the group titles cover every check of the exercise, whatever the filters of the request are, so that the
 * page can show them next to the filters. The collections are always sent, also when they are empty.
 *
 * @param page                the page that was read, from 0; the last one if the request asked for a later one
 * @param totalRows           how many checks match the filters, on all pages together
 * @param statusCounts        how many checks of the exercise are in each state; a state without a check is left out
 * @param tutorialGroupTitles the tutorial groups shown for the students of the exercise, each once
 * @param rows                the checks of this page, ordered by the student's login
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MetisReviewPageDTO(@NotNull int page, @NotNull int totalRows, @JsonInclude @NotNull Map<MetisCheckStatus, Long> statusCounts,
        @JsonInclude @NotNull List<String> tutorialGroupTitles, @JsonInclude @NotNull List<MetisReviewRowDTO> rows) {
}
