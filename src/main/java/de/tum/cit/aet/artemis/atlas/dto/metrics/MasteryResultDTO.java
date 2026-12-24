package de.tum.cit.aet.artemis.atlas.dto.metrics;

import java.time.Instant;
import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MasteryResultDTO(long userId, long exerciseId, double score, Instant scoreModified, Instant resultModified, ZonedDateTime completed) {
}
