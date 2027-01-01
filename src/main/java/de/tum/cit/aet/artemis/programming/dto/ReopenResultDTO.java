package de.tum.cit.aet.artemis.programming.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The answer to a request to reopen archived repositories.
 *
 * @param repositories how many archived repositories were reopened, or would be reopened for a dry run
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ReopenResultDTO(int repositories) {
}
