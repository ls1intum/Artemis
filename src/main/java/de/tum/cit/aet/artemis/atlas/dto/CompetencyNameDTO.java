package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyNameDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, String title,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double masteryProgress) {

    public static CompetencyNameDTO of(RecommendableCompetencyDTO competency) {
        var mastery = competency.mastery();
        return new CompetencyNameDTO(competency.id(), competency.title(),
                CompetencyProgressService.calculateMasteryProgress(mastery.progress(), mastery.confidence(), mastery.masteryThreshold()));
    }
}
