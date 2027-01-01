package de.tum.cit.aet.artemis.exam.repository;

import java.time.Instant;
import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamAttendanceCheckEventDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamLiveEventBaseDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamWideAnnouncementEventDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.ProblemStatementUpdateEventDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.WorkingTimeUpdateEventDTO;

/** The columns of an event and the attempt timing visible in the same database snapshot. Empty histories have one row without an event. */
public record ExamLiveEventHistoryRow(ExamMode examMode, ZonedDateTime examStart, int examWorkingTime, @Nullable ZonedDateTime startedDate, @Nullable Integer activeWorkingTime,
        @Nullable Long eventId, @Nullable String eventType, @Nullable Instant createdDate, @Nullable String textContent, @Nullable String problemStatement,
        @Nullable Long exerciseId, @Nullable String exerciseName, @Nullable Integer newWorkingTime, @Nullable Integer oldWorkingTime, @Nullable Boolean courseWide,
        @Nullable Instant newStartDate, @Nullable Instant newEndDate) {

    /** Returns the event as it is sent to the client, or null for an empty history. */
    public @Nullable ExamLiveEventBaseDTO event() {
        if (eventId == null) {
            return null;
        }
        return switch (eventType) {
            case "ANNOUNCEMENT" -> new ExamWideAnnouncementEventDTO(eventId, createdDate, textContent);
            case "ATTENDANCE_CHECK" -> new ExamAttendanceCheckEventDTO(eventId, createdDate, textContent);
            case "PROBLEM_STATEMENT_UPDATE" -> new ProblemStatementUpdateEventDTO(eventId, createdDate, textContent, problemStatement, exerciseId, exerciseName);
            case "WORKING_TIME_UPDATE" -> new WorkingTimeUpdateEventDTO(eventId, createdDate, newWorkingTime, oldWorkingTime, courseWide, newStartDate, newEndDate);
            case null, default -> throw new IllegalStateException("Unknown type of exam live event " + eventId);
        };
    }

    /** Returns the personal deadline without grace period for a started, unsubmitted attempt with a known duration. */
    public @Nullable ZonedDateTime individualEndDate() {
        if (activeWorkingTime == null) {
            return null;
        }
        var supervisedEnd = examMode == ExamMode.PRACTICE_WITH_SUPERVISED_SESSION ? Exam.supervisedSessionEndDate(examStart, examWorkingTime) : null;
        return StudentExam.individualEndDate(examMode, supervisedEnd, examStart, startedDate, activeWorkingTime);
    }
}
