package de.tum.cit.aet.artemis.iris.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The course tab remains available even when a student has declined to use AI. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisCourseHomeDTO(boolean enabledForCourse, IrisCourseHomeSessionsDTO sessions) {
}
