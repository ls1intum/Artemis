package de.tum.cit.aet.artemis.deimos.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Exercise and owning course details used in the completion email. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DeimosExerciseScopeInfoDTO(String exerciseTitle, Long courseId, String courseTitle) {
}
