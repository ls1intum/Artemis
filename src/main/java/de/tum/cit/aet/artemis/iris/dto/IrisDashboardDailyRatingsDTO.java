package de.tum.cit.aet.artemis.iris.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Daily ratings and the number of final LLM messages, including unrated replies. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardDailyRatingsDTO(LocalDate day, long thumbsUp, long thumbsDown, long total) {
}
