package de.tum.cit.aet.artemis.core.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The requesting account and its membership decision for one course, without loading authorities or roles for other courses. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UserCourseAccessDTO(long id, String login, boolean hasRequiredRole) {
}
