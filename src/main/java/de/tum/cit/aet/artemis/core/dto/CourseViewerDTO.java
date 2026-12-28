package de.tum.cit.aet.artemis.core.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Course membership and staff access for the current viewer. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseViewerDTO(long userId, boolean member, boolean staff, boolean instructor) {
}
