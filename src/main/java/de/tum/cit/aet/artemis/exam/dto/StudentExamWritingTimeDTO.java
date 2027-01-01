package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The start of an exam and the working time of one student exam in it.
 *
 * @param examStartDate when the exam starts
 * @param workingTime   the working time of the student exam in seconds
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentExamWritingTimeDTO(ZonedDateTime examStartDate, Integer workingTime) {

    /**
     * @return the end of the individual working time, counted from the start of the exam
     */
    public ZonedDateTime endDate() {
        return examStartDate.plusSeconds(workingTime);
    }
}
