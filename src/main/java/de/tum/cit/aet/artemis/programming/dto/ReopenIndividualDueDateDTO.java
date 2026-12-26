package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The new individual due date of one participation.
 *
 * @param participationId the participation
 * @param dueDate         the individual due date it shall get, null if it shall have none
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ReopenIndividualDueDateDTO(long participationId, @Nullable ZonedDateTime dueDate) {
}
