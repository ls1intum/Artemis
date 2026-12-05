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
import de.tum.cit.aet.artemis.exam.domain.event.ExamWideAnnouncementEvent;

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
                event, exam.examMode, exam.startDate, exam.workingTime, attempt.startedDate,
                CASE WHEN attempt.started = TRUE AND attempt.submitted IS NOT TRUE THEN attempt.workingTime ELSE NULL END)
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
            SELECT event
            FROM ExamWideAnnouncementEvent event
            WHERE event.examId = :examId AND event.studentExamId IS NULL
            ORDER BY event.createdDate DESC, event.id DESC
            """)
    List<ExamWideAnnouncementEvent> findAnnouncementsByExamId(@Param("examId") long examId);

    /**
     * Delete all events for the given exam.
     *
     * @param examId the id of the exam
     */
    @Modifying
    @Transactional // ok because of delete
    void deleteAllByExamId(long examId);
}
