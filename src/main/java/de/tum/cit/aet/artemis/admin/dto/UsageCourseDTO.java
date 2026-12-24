package de.tum.cit.aet.artemis.admin.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The start date assigns this course to a semester. The enrollment count also determines whether the course qualifies.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UsageCourseDTO(long courseId, ZonedDateTime startDate, long enrollments) {
}
