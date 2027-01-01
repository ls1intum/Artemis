package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/**
 * The exam schedule and mode that decide whether a submission is in time.
 * <p>
 * Read on its own so the submission gate does not have to hydrate the exam entity and, through its eager
 * {@code @ManyToOne} course association, the course as well. The gate reads nothing else from either.
 *
 * @param startDate   when the exam starts
 * @param endDate     when the exam ends
 * @param gracePeriod the grace period in seconds, null if none is configured
 * @param examMode    the mode used to determine the individual end date
 * @param workingTime the configured working time in seconds
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamScheduleDTO(ZonedDateTime startDate, ZonedDateTime endDate, @Nullable Integer gracePeriod, ExamMode examMode, int workingTime) {

    /**
     * @return the end of the scheduled supervised session
     */
    public ZonedDateTime supervisedSessionEndDate() {
        return Exam.supervisedSessionEndDate(startDate, workingTime);
    }

    /**
     * @param now the time to check
     * @return true if this is a practice exam or the supervised session has ended
     */
    public boolean isTestOrPractice(ZonedDateTime now) {
        return Exam.isTestOrPractice(examMode, supervisedSessionEndDate(), now);
    }

    /**
     * @param exam a loaded exam
     * @return the schedule of the exam
     */
    public static ExamScheduleDTO of(Exam exam) {
        return new ExamScheduleDTO(exam.getStartDate(), exam.getEndDate(), exam.getGracePeriod(), exam.getExamMode(), exam.getWorkingTime());
    }
}
