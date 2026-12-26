package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The left join retains an empty practice participation, which takes precedence over a graded one. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipationSubmissionDateDTO(long participationId, @Nullable Long submissionId, @Nullable ZonedDateTime submissionDate) {
}
