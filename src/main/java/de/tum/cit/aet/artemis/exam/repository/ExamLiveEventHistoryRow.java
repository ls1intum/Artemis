package de.tum.cit.aet.artemis.exam.repository;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.domain.event.ExamLiveEvent;

/** An event and the attempt timing visible in the same database snapshot. Empty histories have one row with a null event. */
public record ExamLiveEventHistoryRow(@Nullable ExamLiveEvent event, ExamMode examMode, ZonedDateTime examStart, int examWorkingTime, @Nullable ZonedDateTime startedDate,
        @Nullable Integer activeWorkingTime) {

    /** Returns the personal deadline without grace period for a started, unsubmitted attempt with a known duration. */
    public @Nullable ZonedDateTime individualEndDate() {
        if (activeWorkingTime == null) {
            return null;
        }
        var supervisedEnd = examMode == ExamMode.PRACTICE_WITH_SUPERVISED_SESSION ? Exam.supervisedSessionEndDate(examStart, examWorkingTime) : null;
        return StudentExam.individualEndDate(examMode, supervisedEnd, examStart, startedDate, activeWorkingTime);
    }
}
