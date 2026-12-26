package de.tum.cit.aet.artemis.iris.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonInclude;

/** User messages and unanswered messages grouped by the UTC day of the user message. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardDailyResponsesDTO(LocalDate day, long eligible, long unanswered) {
}
