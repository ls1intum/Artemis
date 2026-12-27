package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.CourseRelation;

/**
 * Entry in the paged course import dialog.
 *
 * @param testCourse whether the course is a test course
 * @param relation   how the course relates to the course the material is imported into, {@link CourseRelation#OTHER} if it is not known
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseForImportDTO(long id, String title, String shortName, String semester, boolean testCourse, CourseRelation relation) {

}
