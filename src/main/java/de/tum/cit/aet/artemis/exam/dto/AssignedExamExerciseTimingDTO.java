package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * An exercise of an attempt that was not handed in, with what is needed to tell whether the working time of the attempt is over.
 *
 * @param exerciseId    the id of the exercise
 * @param workingTime   the working time of the attempt in seconds
 * @param examStartDate the start of the exam
 * @param gracePeriod   the grace period of the exam in seconds
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AssignedExamExerciseTimingDTO(long exerciseId, @Nullable Integer workingTime, ZonedDateTime examStartDate, @Nullable Integer gracePeriod) {

    /**
     * @param now the current time
     * @return whether the working time of the attempt including the grace period is still running
     */
    public boolean isWorkingTimeRunning(ZonedDateTime now) {
        return workingTime != null && !now.isAfter(examStartDate.plusSeconds((long) workingTime + (gracePeriod == null ? 0 : gracePeriod)));
    }
}
