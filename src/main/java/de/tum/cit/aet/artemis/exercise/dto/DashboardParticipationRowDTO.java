package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The dashboard also shows the commit of a programming submission. It never needs a submission's content. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DashboardParticipationRowDTO(ParticipationOverviewRowDTO row, @Nullable String commitHash) {
}
