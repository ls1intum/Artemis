package de.tum.cit.aet.artemis.assessment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The static code analysis category of one issue that was found for a result. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScaCategoryOfResultDTO(long resultId, String category) {
}
