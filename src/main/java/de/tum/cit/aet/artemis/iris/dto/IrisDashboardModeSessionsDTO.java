package de.tum.cit.aet.artemis.iris.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Session and activity counts for one chat mode. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardModeSessionsDTO(String mode, long sessions, long active) {
}
