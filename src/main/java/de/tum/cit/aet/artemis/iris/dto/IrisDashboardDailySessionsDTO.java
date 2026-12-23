package de.tum.cit.aet.artemis.iris.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Sessions grouped by UTC creation day, including those active anywhere in the requested window. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardDailySessionsDTO(LocalDate day, long sessions, long active) {
}
