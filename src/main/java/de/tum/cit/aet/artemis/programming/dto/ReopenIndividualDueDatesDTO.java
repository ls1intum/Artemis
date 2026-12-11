package de.tum.cit.aet.artemis.programming.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * New individual due dates for participations of one exercise, when archived repositories may have to be reopened first.
 *
 * @param changes the changes
 * @param dryRun  whether to only count the repositories that would be reopened
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ReopenIndividualDueDatesDTO(@NotNull @Size(max = 10_000) List<@NotNull @Valid ReopenIndividualDueDateDTO> changes, boolean dryRun) {
}
