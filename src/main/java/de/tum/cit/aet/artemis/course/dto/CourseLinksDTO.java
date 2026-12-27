package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The links of a course to other courses.
 *
 * @param seriesId         the series of the recurring course this course is an instance of, null if there is none
 * @param mainCourseId     the course this test course exists for, null for every course that is not a linked test course
 * @param previousCourseId the previous instance in the series, derived from the start dates, null for the first instance
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseLinksDTO(Long seriesId, Long mainCourseId, Long previousCourseId) {
}
