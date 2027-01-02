package de.tum.cit.aet.artemis.exam.repository;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.event.ExamLiveEvent;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamWideAnnouncementEventDTO;

/**
 * Spring Data JPA repository for the ExamLiveEvent entity.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Repository
public interface ExamLiveEventRepository extends ArtemisJpaRepository<ExamLiveEvent, Long> {

    @Query("""
            SELECT COUNT(event)
            FROM ExamLiveEvent event
            WHERE event.examId = :examId
            """)
    long countByExamId(@Param("examId") long examId);

    /**
     * Reads the personal deadline inputs and all applicable events in one statement, newest event first.
     * The left join preserves the deadline even when the attempt has no events.
     *
     * @param studentExamId the id of the authorized student attempt
     * @return the history rows, or an empty list if the attempt no longer exists
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.repository.ExamLiveEventHistoryRow(
                exam.examMode, exam.startDate, exam.workingTime, attempt.startedDate,
                CASE WHEN attempt.started = TRUE AND attempt.submitted IS NOT TRUE THEN attempt.workingTime ELSE NULL END,
                event.id,
                CASE WHEN TYPE(event) = ExamWideAnnouncementEvent THEN 'ANNOUNCEMENT' WHEN TYPE(event) = ExamAttendanceCheckEvent THEN 'ATTENDANCE_CHECK'
                    WHEN TYPE(event) = ProblemStatementUpdateEvent THEN 'PROBLEM_STATEMENT_UPDATE' WHEN TYPE(event) = WorkingTimeUpdateEvent THEN 'WORKING_TIME_UPDATE' END,
                event.createdDate,
                COALESCE(TREAT(event AS ExamWideAnnouncementEvent).textContent, TREAT(event AS ExamAttendanceCheckEvent).textContent,
                    TREAT(event AS ProblemStatementUpdateEvent).textContent),
                TREAT(event AS ProblemStatementUpdateEvent).problemStatement, TREAT(event AS ProblemStatementUpdateEvent).exerciseId,
                TREAT(event AS ProblemStatementUpdateEvent).exerciseName,
                TREAT(event AS WorkingTimeUpdateEvent).newWorkingTime, TREAT(event AS WorkingTimeUpdateEvent).oldWorkingTime,
                TREAT(event AS WorkingTimeUpdateEvent).courseWide, TREAT(event AS WorkingTimeUpdateEvent).newStartDate,
                TREAT(event AS WorkingTimeUpdateEvent).newEndDate)
            FROM StudentExam attempt
                JOIN attempt.exam exam
                LEFT JOIN ExamLiveEvent event ON event.examId = exam.id AND (event.studentExamId = attempt.id OR event.studentExamId IS NULL)
            WHERE attempt.id = :studentExamId
            ORDER BY event.id DESC
            """)
    List<ExamLiveEventHistoryRow> findHistoryWithTiming(@Param("studentExamId") long studentExamId);

    /**
     * Returns only exam-wide announcements, newest first, including announcements from past exams.
     *
     * @param examId the exam
     * @return the announcements
     */
    @Query("""
            SELECT event.id, event.createdDate, event.textContent
            FROM ExamWideAnnouncementEvent event
            WHERE event.examId = :examId AND event.studentExamId IS NULL
            ORDER BY event.createdDate DESC, event.id DESC
            """)
    List<ExamWideAnnouncementEventDTO> findAnnouncementsByExamId(@Param("examId") long examId);

    /**
     * Delete all events for the given exam.
     *
     * @param examId the id of the exam
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM ExamLiveEvent event
            WHERE event.examId = :examId
            """)
    void deleteAllByExamId(@Param("examId") long examId);
}
