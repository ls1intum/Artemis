package de.tum.cit.aet.artemis.programming.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The registered location, display name and database ID of an exercise's auxiliary repository. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AuxiliaryRepositoryLocationDTO(long id, String name, @Nullable String uri) {
}
