package de.tum.cit.aet.artemis.iris.service.pyris.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A lecture metadata or visibility rejection. Only an exact match of the detail identifies an absent unit.
 *
 * @param detail the reason given by Pyris
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PyrisErrorResponseDTO(@Nullable String detail) {
}
