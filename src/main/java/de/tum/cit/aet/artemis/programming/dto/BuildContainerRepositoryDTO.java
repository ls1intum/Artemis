package de.tum.cit.aet.artemis.programming.dto;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.programming.domain.RepositoryType;

/**
 * A repository that is checked out into a {@link BuildContainerDTO build container}.
 * <p>
 * A container only selects which of the exercise's repositories are provisioned into it; where a repository is checked
 * out remains configured per exercise via the checkout paths of its build config. Scoping the repositories per
 * container is what keeps trusted and untrusted code apart: a container that does not list the test repository never
 * receives the instructor's test files. A repository is selected by its type alone; {@link RepositoryType#AUXILIARY}
 * selects every auxiliary repository of the exercise.
 * <p>
 * Selecting a single repository by name is not supported. The request mapper ignores properties it does not know, so a
 * name would be dropped silently and the selection would provide every auxiliary repository, including ones the caller
 * meant to exclude. The name is therefore read, and {@code BuildPlanConfigurationValidator} rejects a selection that
 * sets it.
 *
 * @param type the type of the repository
 * @param name the name of a single repository, which is rejected; null for every valid selection
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record BuildContainerRepositoryDTO(@NotNull RepositoryType type, @Nullable String name) {

    /**
     * Selects the repositories of the given type.
     *
     * @param type the type of the repository
     */
    public BuildContainerRepositoryDTO(RepositoryType type) {
        this(type, null);
    }
}
