package de.tum.cit.aet.artemis.core.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** An item label that can be resolved without loading the item or its associations. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ContentTitleDTO(long id, @Nullable String title) {
}
