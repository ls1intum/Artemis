package de.tum.cit.aet.artemis.atlas.dto.metrics;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.CompetencyProgressConfidenceReason;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MasteryProgressDTO(long userId, Double progress, Double confidence, CompetencyProgressConfidenceReason confidenceReason, Instant modified) {
}
