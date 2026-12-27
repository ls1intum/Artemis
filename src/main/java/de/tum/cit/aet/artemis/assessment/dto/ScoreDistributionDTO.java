package de.tum.cit.aet.artemis.assessment.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A null score identifies participants with eligible practice work but no rated result. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScoreDistributionDTO(long amount, @Nullable Double score) {
}
