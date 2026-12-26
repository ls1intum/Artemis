package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/** The course switcher needs the client URL of the stored icon. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseDropdownDTO(Long id, String title, String courseIcon) {

    public CourseDropdownDTO {
        courseIcon = ServedFileUrl.courseIcon(id, courseIcon);
    }
}
