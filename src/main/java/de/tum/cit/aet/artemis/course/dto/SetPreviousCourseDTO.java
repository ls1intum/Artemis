package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Request body to change the previous instance of a course.
 *
 * @param previousCourseId the earlier instance of the same recurring course, null to take the course out of its series
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SetPreviousCourseDTO(Long previousCourseId) {
}
