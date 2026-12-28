package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseCompetencySummaryDTO(long exerciseId, long competencyId, String title, CompetencyTaxonomy taxonomy, double weight, boolean generatedByAi) {
}
