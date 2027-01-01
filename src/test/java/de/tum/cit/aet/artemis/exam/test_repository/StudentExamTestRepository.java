package de.tum.cit.aet.artemis.exam.test_repository;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;

@Lazy
@Repository
@Primary
public interface StudentExamTestRepository extends StudentExamRepository {

    /**
     * Only tests assert on the whole set of student exams of an exam; production code reads what it needs by id.
     *
     * @param examId the exam to query for
     * @return the non test-run student exams of the exam
     */
    @Query("""
            SELECT se
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.testRun = FALSE
            """)
    Set<StudentExam> findByExamId(@Param("examId") long examId);

    List<StudentExam> findAllByExamId_AndTestRunIsTrue(Long examId);

    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
                LEFT JOIN FETCH e.studentParticipations sp
                LEFT JOIN FETCH sp.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.assessor a
            WHERE se.exam.id = :examId
            	AND se.testRun = TRUE
            	AND se.user.id = sp.student.id
            """)
    List<StudentExam> findAllTestRunsWithExercisesParticipationsSubmissionsResultsByExamId(@Param("examId") Long examId);

    /**
     * Get all student exams for the given exam id with exercises.
     *
     * @param ids the ids of the student exams
     * @return the list of student exams with exercises
     */
    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
            WHERE se.id IN :ids
            """)
    List<StudentExam> findAllWithEagerExercisesById(@Param("ids") List<Long> ids);

    // Normally, there should only be one student exam for the same user/exam pair (except test runs for instructors)
    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
            WHERE se.testRun = FALSE
                AND se.exam.id = :examId
                AND se.user.id = :userId
            """)
    List<StudentExam> findAllWithExercisesByUserIdAndExamId(@Param("userId") long userId, @Param("examId") long examId);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentExam se
            SET se.started = :started,
                se.startedDate = :startedDate,
                se.submitted = :submitted,
                se.submissionDate = :submissionDate
            WHERE se.id = :studentExamId
            """)
    void updateStartAndHandIn(@Param("studentExamId") long studentExamId, @Param("started") boolean started, @Param("startedDate") ZonedDateTime startedDate,
            @Param("submitted") boolean submitted, @Param("submissionDate") ZonedDateTime submissionDate);

    /**
     * Saves a student exam together with its start and hand-in. A plain save writes these columns only for a new student exam.
     *
     * @param studentExam the student exam to save
     * @return the saved student exam
     */
    default StudentExam saveWithStartAndHandIn(StudentExam studentExam) {
        StudentExam savedStudentExam = save(studentExam);
        updateStartAndHandIn(savedStudentExam.getId(), studentExam.isStarted(), studentExam.getStartedDate(), studentExam.isSubmitted(), studentExam.getSubmissionDate());
        return savedStudentExam;
    }

    /**
     * Get the maximal working time of all student exams for the exam with the given id.
     *
     * @param examId the id of the exam
     * @return the maximum of all student exam working times for the given exam
     * @throws EntityNotFoundException if no student exams could be found
     */
    @NonNull
    default Integer findMaxWorkingTimeByExamIdElseThrow(Long examId) {
        return getArbitraryValueElseThrow(findMaxWorkingTimeByExamId(examId), Long.toString(examId));
    }

    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
            WHERE (se.testRun = FALSE OR (se.testRun IS NULL AND se.examMode = de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL))
                AND e.id = :exerciseId
                AND se.user.id = :userId
            """)
    Optional<StudentExam> findByExerciseIdAndUserId(@Param("exerciseId") long exerciseId, @Param("userId") long userId);

    Optional<StudentExam> findFirstByExamIdAndUserIdOrderByCreatedDateDesc(long examId, long userId);

    default StudentExam findOneByExamIdAndUserIdElseThrow(long examId, long userId) {
        return getValueElseThrow(findFirstByExamIdAndUserIdOrderByCreatedDateDesc(examId, userId));
    }
}
