package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Write permission for the current viewer and, when applicable, the time at which it expires. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record RepositoryWriteAccessDTO(boolean writable, @Nullable ZonedDateTime deadline) {
}
