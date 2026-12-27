package de.tum.cit.aet.artemis.iris.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Eligible and unanswered user messages for one chat mode. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardModeResponsesDTO(String mode, long eligible, long unanswered) {
}
