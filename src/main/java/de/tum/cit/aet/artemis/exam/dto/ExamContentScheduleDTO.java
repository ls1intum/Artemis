package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/**
 * The settings of an exam that decide whether a student may read its content.
 *
 * @param examId                     the id of the exam
 * @param courseId                   the id of the course of the exam
 * @param examMode                   the exam mode
 * @param startDate                  when the exam starts
 * @param gracePeriod                the grace period in seconds, null if none is configured
 * @param examSummaryPublicationDate when the summary is published, null if it is available right after the submission
 * @param publishResultsDate         when the results are published, null if this is not set
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamContentScheduleDTO(long examId, long courseId, ExamMode examMode, @Nullable ZonedDateTime startDate, @Nullable Integer gracePeriod,
        @Nullable ZonedDateTime examSummaryPublicationDate, @Nullable ZonedDateTime publishResultsDate) {

    /**
     * @return true if the exam summary may be shown to students, see {@link Exam#isExamSummaryPublished()}
     */
    public boolean isExamSummaryPublished() {
        return Exam.isExamSummaryPublished(examMode, examSummaryPublicationDate, publishResultsDate);
    }
}
