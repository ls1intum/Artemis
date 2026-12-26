package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Entry in the paged course import dialog. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseForImportDTO(long id, String title, String shortName, String semester) {
}
