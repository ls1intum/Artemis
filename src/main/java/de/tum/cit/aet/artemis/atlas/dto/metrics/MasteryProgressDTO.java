package de.tum.cit.aet.artemis.atlas.dto.metrics;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.CompetencyProgressConfidenceReason;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MasteryProgressDTO(long competencyId, long userId, Double progress, Double confidence, CompetencyProgressConfidenceReason confidenceReason, Instant modified) {

    public boolean matches(CompetencyProgress value) {
        return value.getProgress().equals(progress) && value.getConfidence().equals(confidence) && value.getConfidenceReason() == confidenceReason;
    }
}
