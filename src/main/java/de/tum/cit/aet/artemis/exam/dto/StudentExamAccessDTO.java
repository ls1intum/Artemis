package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.StudentExam;

/**
 * What deciding whether a user may read a student exam needs to know about it, without its eager exam and user.
 *
 * @param id          the id of the student exam
 * @param userId      the id of the student, null for an attempt that is not assigned to anyone
 * @param testRun     whether the student exam is an instructor test run
 * @param submitted   whether the student has handed the exam in
 * @param startedDate when the student started, only relevant for practice exams
 * @param workingTime the working time in seconds
 * @param exam        the settings of the exam the student exam belongs to
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentExamAccessDTO(long id, @Nullable Long userId, @Nullable Boolean testRun, @Nullable Boolean submitted, @Nullable ZonedDateTime startedDate,
        @Nullable Integer workingTime, ExamContentScheduleDTO exam) {

    /**
     * @return true if the student exam is an instructor test run
     */
    public boolean isTestRun() {
        return Boolean.TRUE.equals(testRun);
    }

    /**
     * @return true if the content is withheld until the submission overview is visible, see {@link StudentExam#isContentWithheldUntilSummary()}
     */
    public boolean isContentWithheldUntilSummary() {
        return StudentExam.isContentWithheldUntilSummary(testRun, submitted, workingTime, exam.examMode(), exam.isExamSummaryPublished(), exam.startDate(), exam.gracePeriod(),
                startedDate);
    }
}
