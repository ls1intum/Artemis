package de.tum.cit.aet.artemis.modeling.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ModelingSubmissionDateDTO(long id, ZonedDateTime submissionDate) {
}
