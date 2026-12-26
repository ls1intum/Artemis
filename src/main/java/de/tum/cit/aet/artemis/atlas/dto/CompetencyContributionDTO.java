package de.tum.cit.aet.artemis.atlas.dto;

import jakarta.validation.constraints.NotEmpty;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyContributionDTO(long competencyId, @NotEmpty String title, double weight, double mastery) {

    /** Projects a single learning object link with the requesting user's optional progress. */
    public CompetencyContributionDTO(long competencyId, String title, double weight, @Nullable Double progress, @Nullable Double confidence) {
        this(competencyId, title, weight, CompetencyProgressService.calculateMastery(progress, confidence));
    }
}
