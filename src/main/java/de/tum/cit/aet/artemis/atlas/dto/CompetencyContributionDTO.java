package de.tum.cit.aet.artemis.atlas.dto;

import jakarta.validation.constraints.NotEmpty;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyContributionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long competencyId, @NotEmpty String title,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double weight, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double mastery) {

    /** Projects a single learning object link with the requesting user's optional progress. */
    public CompetencyContributionDTO(long competencyId, String title, double weight, @Nullable Double progress, @Nullable Double confidence) {
        this(competencyId, title, weight, CompetencyProgressService.calculateMastery(progress, confidence));
    }
}
