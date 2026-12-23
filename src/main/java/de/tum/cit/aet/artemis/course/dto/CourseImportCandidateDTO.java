package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Database projection for the import search. The series and main course IDs are used only to compute the relation returned to the user. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseImportCandidateDTO(long id, String title, String shortName, String semester, boolean testCourse, Long seriesId, Long mainCourseId) {
}
