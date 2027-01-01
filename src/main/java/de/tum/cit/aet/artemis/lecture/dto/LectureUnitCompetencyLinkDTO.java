package de.tum.cit.aet.artemis.lecture.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;

/** Database projection of the link between a lecture unit and a competency. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitCompetencyLinkDTO(long competencyId, String title, @Nullable CompetencyTaxonomy taxonomy, double weight, boolean generatedByAi) {

    /** @return the link in the form in which the lecture page receives it */
    public LectureDetailsDTO.CompetencyLinkDTO toResponse() {
        return new LectureDetailsDTO.CompetencyLinkDTO(new LectureDetailsDTO.CompetencyDTO(competencyId, title, taxonomy), weight, generatedByAi);
    }
}
