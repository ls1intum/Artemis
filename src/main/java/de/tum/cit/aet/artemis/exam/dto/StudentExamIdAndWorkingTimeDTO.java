package de.tum.cit.aet.artemis.exam.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The stored working time of one student exam.
 *
 * @param studentExamId the id of the student exam
 * @param workingTime   the working time in seconds
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentExamIdAndWorkingTimeDTO(long studentExamId, int workingTime) {
}
