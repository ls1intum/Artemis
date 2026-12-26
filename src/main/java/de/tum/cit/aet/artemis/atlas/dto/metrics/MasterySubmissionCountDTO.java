package de.tum.cit.aet.artemis.atlas.dto.metrics;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MasterySubmissionCountDTO(long userId, long exerciseId, long submissions) {
}
