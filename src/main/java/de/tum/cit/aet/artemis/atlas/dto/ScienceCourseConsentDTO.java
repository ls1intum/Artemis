package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScienceCourseConsentDTO(Long courseId, Boolean active, boolean scienceEnabled) {
}
