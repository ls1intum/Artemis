package de.tum.cit.aet.artemis.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Distinct instructors and distinct tutors (including editors). A person can belong to both groups.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StaffUsageDTO(long instructors, long tutors) {
}
