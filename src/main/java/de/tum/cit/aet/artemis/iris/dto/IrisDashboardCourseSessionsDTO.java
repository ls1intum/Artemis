package de.tum.cit.aet.artemis.iris.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A ranked course with its current title, if available. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardCourseSessionsDTO(long courseId, long sessions, @Nullable String title) {
}
