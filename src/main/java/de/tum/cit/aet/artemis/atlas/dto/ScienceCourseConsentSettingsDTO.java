package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScienceCourseConsentSettingsDTO(Long courseId, String courseTitle, String courseShortName, Boolean active, boolean scienceEnabled, boolean hasDataToDelete) {
}
