package de.tum.cit.aet.artemis.sandbox.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The save of the change of a policy suggestion.
 *
 * @param commitHash the commit of the exercise-tests repository that holds the change. If the same request was saved before, e.g. because its answer was lost,
 *                       that is the commit of then, which need not be the head commit any more
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxSuggestionSaveResultDTO(String commitHash) {
}
