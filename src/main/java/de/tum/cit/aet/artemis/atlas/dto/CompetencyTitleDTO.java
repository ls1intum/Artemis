package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The id and the title of a course competency. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyTitleDTO(long id, String title) {
}
