package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScienceCourseConsentSettingsDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long courseId, String courseTitle, String courseShortName, Boolean active,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean scienceEnabled, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasDataToDelete) {
}
