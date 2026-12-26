package de.tum.cit.aet.artemis.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Non-tutorial lectures, including empty lectures, and the total number of their units.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUsageDTO(long lectures, long lectureUnits) {
}
