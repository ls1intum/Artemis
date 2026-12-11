package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A date that is about to change, for the end of a course or the due date of an exercise, when archived repositories may have to be reopened first.
 *
 * @param newDate the date it shall get, null if it shall have none
 * @param dryRun  whether to only count the repositories that would be reopened
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ReopenDateChangeDTO(@Nullable ZonedDateTime newDate, boolean dryRun) {
}
