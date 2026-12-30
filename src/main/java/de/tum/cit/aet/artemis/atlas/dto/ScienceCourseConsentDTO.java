package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScienceCourseConsentDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long courseId, Boolean active,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean scienceEnabled) {
}
