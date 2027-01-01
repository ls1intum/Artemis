package de.tum.cit.aet.artemis.quiz.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchAssignmentDTO;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchTimingDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseForCourseDTO;

/**
 * Spring Data JPA repository for the QuizBatch entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface QuizBatchRepository extends ArtemisJpaRepository<QuizBatch, Long> {

    @Query("""
            SELECT q.id, b.id, b.password, b.startTime
            FROM QuizBatch b
                JOIN b.quizExercise q
            WHERE q.course.id = :courseId
                AND (q.quizMode = de.tum.cit.aet.artemis.quiz.domain.QuizMode.SYNCHRONIZED
                    OR (q.quizMode = de.tum.cit.aet.artemis.quiz.domain.QuizMode.BATCHED AND b.creator = :userId))
            """)
    List<QuizExerciseForCourseDTO.BatchRowDTO> findVisibleForCourseList(@Param("courseId") long courseId, @Param("userId") long userId);

    /**
     * Start a batch once, allowing a scheduled start to be brought forward only if it has not changed since authorization.
     *
     * @param batchId       the authorized batch
     * @param previousStart the observed start time, or null for an unscheduled batch
     * @param now           the time of the request
     * @param start         the start time capped by the quiz deadline
     * @return one if this request started the batch, zero if its start is already effective or changed concurrently
     */
    @Transactional
    @Modifying
    @Query("""
            UPDATE QuizBatch b
            SET b.startTime = :start
            WHERE b.id = :batchId
                AND (b.startTime IS NULL OR (b.startTime = :previousStart AND b.startTime > :now))
            """)
    int startIfPending(@Param("batchId") long batchId, @Param("previousStart") ZonedDateTime previousStart, @Param("now") ZonedDateTime now, @Param("start") ZonedDateTime start);

    Set<QuizBatch> findAllByQuizExercise(QuizExercise quizExercise);

    Set<QuizBatch> findAllByQuizExerciseAndCreator(QuizExercise quizExercise, Long creator);

    // Prefer a previous assignment, otherwise return the shared batch even on the first visit.
    @Query("""
            SELECT batch.id, batch.startTime
            FROM QuizBatch batch
            WHERE batch.quizExercise.id = :quizExerciseId
            ORDER BY CASE WHEN EXISTS (
                SELECT 1
                FROM QuizSubmission submission
                    JOIN TREAT(submission.participation AS StudentParticipation) participation
                WHERE submission.quizBatch = batch.id AND participation.exercise.id = :quizExerciseId AND participation.student.login = :login
            ) THEN 0 ELSE 1 END, batch.id
            LIMIT 1
            """)
    Optional<QuizBatchTimingDTO> findSynchronizedBatch(long quizExerciseId, String login);

    Optional<QuizBatch> findByQuizExerciseAndPassword(QuizExercise quizExercise, String password);

    Optional<QuizBatch> findFirstByQuizExercise(QuizExercise quizExercise);

    /**
     * Retrieve QuizBatch for given quiz exercise and studentLogin
     *
     * @param quizExerciseId the id of the quiz exercise for which QuizBatch is to be retrieved
     * @param studentLogin   the login of the student for which QuizBatch is to be retrieved
     * @return QuizBatch for given quiz exercise and studentLogin
     */
    @Query("""
            SELECT quizBatch.id, quizBatch.startTime
            FROM QuizBatch quizBatch
                JOIN QuizSubmission submission ON quizBatch.id = submission.quizBatch
                JOIN TREAT(submission.participation AS StudentParticipation) participation
            WHERE participation.exercise.id = :quizExerciseId
                AND participation.student.login = :studentLogin
            """)
    Optional<QuizBatchTimingDTO> findByQuizExerciseIdAndStudentLogin(@Param("quizExerciseId") long quizExerciseId, @Param("studentLogin") String studentLogin);

    // Only the exercise details response includes the password for the student's own batch.
    @Query("""
            SELECT batch.id, batch.startTime, batch.password
            FROM QuizBatch batch
                JOIN QuizSubmission submission ON submission.quizBatch = batch.id
                JOIN TREAT(submission.participation AS StudentParticipation) participation
            WHERE batch.quizExercise.id = :quizExerciseId
                AND participation.exercise.id = :quizExerciseId
                AND participation.student.login = :studentLogin
            """)
    Optional<QuizBatchAssignmentDTO> findAssignedBatchForDetails(long quizExerciseId, String studentLogin);

    /**
     * Checks whether a student joined a quiz batch, i.e. has a quiz submission assigned to it.
     *
     * @param quizBatchId the id of the quiz batch
     * @param login       the login of the student
     * @return true if the student joined the batch
     */
    @Query("""
            SELECT COUNT(submission) > 0
            FROM QuizSubmission submission
                JOIN TREAT(submission.participation AS StudentParticipation) participation
            WHERE submission.quizBatch = :quizBatchId
                AND participation.student.login = :login
            """)
    boolean existsByIdAndJoinedStudentLogin(@Param("quizBatchId") long quizBatchId, @Param("login") String login);

    @Query("""
            SELECT quizBatch.quizExercise.id
            FROM QuizBatch quizBatch
            WHERE quizBatch.id = :quizBatchId
            """)
    Optional<Long> findQuizExerciseIdById(@Param("quizBatchId") long quizBatchId);

    @Query("""
            SELECT COUNT(quizBatch) > 0
            FROM QuizBatch quizBatch
            WHERE quizBatch.id = :quizBatchId
                AND quizBatch.quizExercise.quizMode = de.tum.cit.aet.artemis.quiz.domain.QuizMode.SYNCHRONIZED
            """)
    boolean existsByIdAndSynchronizedQuizExercise(@Param("quizBatchId") long quizBatchId);

    /**
     * Clamp every batch's startTime so it cannot start later than the last moment compatible with the new dueDate,
     * used by END_NOW. Mirrors {@link de.tum.cit.aet.artemis.quiz.service.QuizBatchService#quizBatchStartDate} but
     * evaluated entirely in the database as a single statement.
     * <ul>
     * <li>If the batch has no startTime yet, leave it untouched.</li>
     * <li>If {@code lastStart} is before the batch's current startTime, pull the batch back to {@code lastStart}.</li>
     * <li>Otherwise leave it untouched.</li>
     * </ul>
     *
     * @param quizExerciseId the exercise whose batches should be clamped
     * @param lastStart      the latest permissible start time given the new dueDate and the quiz duration (newDueDate − duration − gracePeriod)
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE QuizBatch b
            SET b.startTime = CASE
                WHEN b.startTime IS NULL THEN b.startTime
                WHEN :lastStart < b.startTime THEN :lastStart
                ELSE b.startTime
                END
            WHERE b.quizExercise.id = :quizExerciseId
            """)
    void clampBatchStartTimesForEndNow(@Param("quizExerciseId") Long quizExerciseId, @Param("lastStart") ZonedDateTime lastStart);
}
