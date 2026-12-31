package de.tum.cit.aet.artemis.exam.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.LockModeType;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.security.RandomUtil;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.AssignedExamExerciseTimingDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamConductionCountsDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoreAssignmentDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamStudentDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamAccessDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamDTO.PracticeAttemptDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamExerciseStartDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamIdAndWorkingTimeDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamSubmissionGateDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWorkingPeriodDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWritingTimeDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseRowDTO;
import de.tum.cit.aet.artemis.exam.dto.detail.StudentExamDetailRowDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;

/**
 * Spring Data JPA repository for the StudentExam entity.
 * Only an explicit true marks an instructor test run. A legacy null flag denotes a regular attempt,
 * as in {@link StudentExam#isTestRun()} and the unique index for real exams.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Repository
public interface StudentExamRepository extends ArtemisJpaRepository<StudentExam, Long> {

    @Query("""
            SELECT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam
                LEFT JOIN FETCH e.course
                LEFT JOIN FETCH se.exam ex
                LEFT JOIN FETCH ex.course
                LEFT JOIN FETCH se.user
            WHERE se.id = :studentExamId
            """)
    Optional<StudentExam> findWithExercisesById(@Param("studentExamId") Long studentExamId);

    /**
     * Finds the id of the exam a student exam belongs to, without loading the student exam or the exam.
     *
     * @param studentExamId the id of the student exam
     * @return the id of the exam, or empty if the student exam does not exist
     */
    @Query("""
            SELECT e.id
            FROM StudentExam se
                JOIN se.exam e
            WHERE se.id = :studentExamId
            """)
    Optional<Long> findExamIdById(@Param("studentExamId") Long studentExamId);

    // exercises.exerciseGroup and its exam are eager @ManyToOne associations, so without them here Hibernate issues one
    // secondary select per exercise of the student exam
    @EntityGraph(type = LOAD, attributePaths = { "exercises", "exercises.exerciseGroup", "exercises.exerciseGroup.exam", "studentParticipations" })
    Optional<StudentExam> findWithExercisesAndStudentParticipationsById(Long studentExamId);

    @EntityGraph(attributePaths = "studentParticipations")
    Optional<StudentExam> findWithStudentParticipationsById(long studentExamId);

    /**
     * Link the already persisted participations to the attempt. Managing the owning collection is enough to
     * write the join rows without merging the detached exam, exercises and participations.
     *
     * @param studentExamId the practice exam attempt
     * @param generated     successfully initialized participations, in exercise order
     * @return the links to use for conduction, including work another preparation already linked
     */
    @Transactional // ok because the association must be updated on the managed student exam
    default Set<StudentParticipation> appendPracticeParticipations(long studentExamId, List<StudentParticipation> generated) {
        var studentExam = getValueElseThrow(findWithStudentParticipationsById(studentExamId), studentExamId);
        var linked = studentExam.getStudentParticipations();
        // Keep a link that is at least as new, because autosave targets the newest participation. Replace older and incomplete links
        // of this attempt only. Other attempts keep their own history.
        var retained = new HashSet<Long>();
        for (var participation : linked) {
            if (participation.isAtLeastInitialized()
                    && generated.stream().noneMatch(other -> other.getExercise().getId().equals(participation.getExercise().getId()) && other.getId() > participation.getId())) {
                retained.add(participation.getExercise().getId());
            }
        }
        var additions = generated.stream().filter(participation -> !retained.contains(participation.getExercise().getId())).toList();
        if (!additions.isEmpty()) {
            Set<Long> replaced = new HashSet<>();
            additions.forEach(participation -> replaced.add(participation.getExercise().getId()));
            linked.removeIf(participation -> replaced.contains(participation.getExercise().getId()));
            linked.addAll(additions);
        }
        return new HashSet<>(linked);
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.detail.StudentExamDetailRowDTO(se.id, se.examMode, se.workingTime, se.started, se.startedDate, se.submitted, se.submissionDate,
                COALESCE(se.testRun, FALSE), se.createdDate, u.id, u.login, u.firstName, u.lastName, u.email, u.registrationNumber,
                new de.tum.cit.aet.artemis.exam.dto.summary.ExamForSummaryDTO(
                    new de.tum.cit.aet.artemis.exam.dto.conduction.ExamForConductionDTO(ex.id, ex.title, ex.moduleNumber, ex.courseName, ex.examiner, ex.examMode,
                        ex.examWithAttendanceCheck, ex.visibleDate, ex.startDate, ex.endDate, ex.gracePeriod, ex.workingTime, ex.startText, ex.endText, ex.confirmationStartText,
                        ex.confirmationEndText, COALESCE(ex.examMaxPoints, 0), ex.randomizeExerciseOrder, ex.numberOfExercisesInExam,
                        COALESCE(ex.numberOfCorrectionRoundsInExam, 1),
                        new de.tum.cit.aet.artemis.exam.dto.CourseForStudentExamDTO(c.id, c.accuracyOfScores, c.maxComplaintTextLimit, c.maxComplaintResponseTextLimit)),
                    ex.publishResultsDate, ex.exampleSolutionPublicationDate, ex.examStudentReviewStart, ex.examStudentReviewEnd))
            FROM StudentExam se
                JOIN se.user u
                JOIN se.exam ex
                JOIN ex.course c
            WHERE se.id = :studentExamId
            """)
    Optional<StudentExamDetailRowDTO> findDetailRowById(@Param("studentExamId") long studentExamId);

    /**
     * Finds the exercises of a student exam. The values of the exercise types come from joins, because TREAT in the select list leaves out the exercises of all other types.
     *
     * @param studentExamId the id of the student exam
     * @return the exercises in the order in which the student sees them
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseRowDTO(TYPE(e), e.id, e.title, e.shortName, e.maxPoints, e.bonusPoints, e.difficulty, e.mode,
                e.includedInOverallScore, e.problemStatement, e.presentationScoreEnabled, COALESCE(e.secondCorrectionEnabled, FALSE), e.allowComplaintsForAutomaticAssessments,
                e.assessmentType, e.dueDate, new de.tum.cit.aet.artemis.exam.dto.conduction.ExerciseGroupForConductionDTO(eg.id, eg.title, eg.isMandatory),
                new de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseRowDTO$QuizRowDTO(quiz.duration, quiz.quizMode,
                    quiz.randomizeQuestionOrder),
                new de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseRowDTO$ProgrammingRowDTO(programming.allowOfflineIde,
                    programming.allowOnlineEditor, COALESCE(programming.allowOnlineIde, FALSE), programming.packageName,
                    programming.programmingLanguage, programming.projectKey, programming.projectType,
                    COALESCE(programming.releaseTestsWithExampleSolution, FALSE), programming.showTestNamesToStudents,
                    programming.staticCodeAnalysisEnabled, COALESCE(programming.testCasesChanged, FALSE)),
                modeling.diagramType, fileUpload.filePattern)
            FROM StudentExam se
                JOIN se.exercises e
                JOIN e.exerciseGroup eg
                LEFT JOIN QuizExercise quiz ON quiz.id = e.id
                LEFT JOIN ProgrammingExercise programming ON programming.id = e.id
                LEFT JOIN ModelingExercise modeling ON modeling.id = e.id
                LEFT JOIN FileUploadExercise fileUpload ON fileUpload.id = e.id
            WHERE se.id = :studentExamId
            ORDER BY INDEX(e)
            """)
    List<ExamExerciseRowDTO> findExerciseRowsById(@Param("studentExamId") long studentExamId);

    // A real exam can have only one regular attempt. Keep the existing explicit flag for singular practice lookups,
    // where a legacy row can coexist with the current attempt.
    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam
                JOIN FETCH se.exam ex
                JOIN FETCH ex.course
                JOIN FETCH se.user
            WHERE (se.testRun = :isTestRun
                OR (:isTestRun = FALSE AND se.testRun IS NULL AND se.examMode = de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL))
                AND se.exam.id = :examId
                AND se.user.id = :userId
            """)
    Optional<StudentExam> findWithExercisesByUserIdAndExamId(@Param("userId") long userId, @Param("examId") long examId, @Param("isTestRun") boolean isTestRun);

    /**
     * Reads only what the submission gate needs about a student exam, and lets the database answer whether the given
     * exercise belongs to it. Replaces loading the student exam with its whole (polymorphic) exercise collection on a
     * path that runs on every autosave.
     * <p>
     * Returns the same candidates as exam access. Practice resumption requires an explicit false test-run flag.
     * Real exams and active supervised sessions also admit legacy attempts with no flag.
     *
     * @param userId     the id of the student
     * @param examId     the id of the exam
     * @param exerciseId the id of the exercise the student wants to submit for
     * @param practice   whether the exam currently allows practice attempts
     * @return the submission gate projections, newest first
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.StudentExamSubmissionGateDTO(
                se.id,
                se.submitted,
                se.submissionDate,
                se.workingTime,
                se.startedDate,
                se.createdDate,
                (SELECT COUNT(e.id) FROM se.exercises e WHERE e.id = :exerciseId),
                new de.tum.cit.aet.artemis.exam.dto.ExamScheduleDTO(exam.startDate, exam.endDate, exam.gracePeriod, exam.examMode, exam.workingTime)
            )
            FROM StudentExam se
                JOIN se.exam exam
            WHERE (se.testRun = FALSE OR (:practice = FALSE AND se.testRun IS NULL))
                AND se.exam.id = :examId
                AND se.user.id = :userId
            ORDER BY se.createdDate DESC, se.id DESC
            """)
    List<StudentExamSubmissionGateDTO> findSubmissionGatesByUserIdAndExamId(@Param("userId") long userId, @Param("examId") long examId, @Param("exerciseId") long exerciseId,
            @Param("practice") boolean practice);

    /**
     * Resolves competing supervised attempts using the same latest participation as the practice submission write.
     *
     * @param userId     the student
     * @param examId     the exam being conducted
     * @param exerciseId the exercise being saved
     * @return the attempt linked to the student's latest participation, or none before preparation
     */
    @Query("""
            SELECT se.id
            FROM StudentExam se
                JOIN se.studentParticipations p
            WHERE se.exam.id = :examId
                AND se.user.id = :userId
                AND p.id = (
                    SELECT target.id
                    FROM StudentParticipation target
                    WHERE target.exercise.id = :exerciseId
                        AND target.student.id = :userId
                    ORDER BY target.initializationDate DESC, target.id DESC
                    LIMIT 1
                )
            """)
    Optional<Long> findAttemptIdForLatestParticipation(@Param("userId") long userId, @Param("examId") long examId, @Param("exerciseId") long exerciseId);

    /**
     * Finds students with multiple regular attempts, including unsubmitted attempts.
     *
     * @param examId the practice exam
     * @param userId the student to check, or null for the whole exam
     * @return students whose participations must be resolved by attempt instead of by student and exercise
     */
    @Query("""
            SELECT se.user.id
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.testRun IS NOT TRUE
                AND se.user IS NOT NULL
                AND (:userId IS NULL OR se.user.id = :userId)
            GROUP BY se.user.id
            HAVING COUNT(se.id) > 1
            """)
    Set<Long> findUserIdsWithRetakes(@Param("examId") long examId, @Param("userId") Long userId);

    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
            WHERE COALESCE(se.testRun, FALSE) = :isTestRun
                AND se.exam.id = :examId
                AND se.user.id = :userId
            """)
    List<StudentExam> findAllWithExercisesByUserIdAndExamId(@Param("userId") long userId, @Param("examId") long examId, @Param("isTestRun") boolean isTestRun);

    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
                LEFT JOIN FETCH e.studentParticipations sp
                LEFT JOIN FETCH sp.submissions s
            WHERE se.id = :studentExamId
                AND COALESCE(se.testRun, FALSE) = :isTestRun
            """)
    Optional<StudentExam> findWithExercisesParticipationsSubmissionsById(@Param("studentExamId") long studentExamId, @Param("isTestRun") boolean isTestRun);

    /**
     * Counts the user's other test runs of the same exam that are not submitted yet.
     * <p>
     * Test-run participations are shared between the user's runs of an exercise, so an unsubmitted run can still
     * overwrite the submission an already submitted run points at.
     *
     * @param examId        the id of the exam the test runs belong to
     * @param userId        the id of the user owning the test runs
     * @param studentExamId the test run to exclude, i.e. the one being acted on
     * @return how many other test runs of this user and exam are still unsubmitted
     */
    @Query("""
            SELECT COUNT(se)
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.user.id = :userId
                AND se.testRun = TRUE
                AND se.id <> :studentExamId
                AND (se.submitted IS NULL OR se.submitted = FALSE)
            """)
    long countOtherUnsubmittedTestRuns(@Param("examId") long examId, @Param("userId") long userId, @Param("studentExamId") long studentExamId);

    @Query("""
            SELECT se.id, se.workingTime, se.started, se.startedDate, se.submitted, se.submissionDate
            FROM StudentExam se
                JOIN se.user u
            WHERE se.exam.id = :examId
                AND se.testRun IS NOT TRUE
            """)
    List<StudentExamDTO> findStudentExamSummariesByExamId(@Param("examId") long examId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.ExamStudentDTO$StudentExamSummaryDTO(
                se.user.id, se.id, se.workingTime, se.started, se.submitted,
                se.startedDate, se.submissionDate, COUNT(sess.id)
            )
            FROM StudentExam se
                LEFT JOIN se.examSessions sess
            WHERE se.exam.id = :examId
                AND se.testRun IS NOT TRUE
                AND se.user.id IN :userIds
            GROUP BY se.user.id, se.id, se.workingTime, se.started, se.submitted,
                     se.startedDate, se.submissionDate
            """)
    /**
     * Returns a {@link ExamStudentDTO.StudentExamSummaryDTO} for each non-test-run {@link StudentExam} whose user is in {@code userIds}.
     * The number of exam sessions is returned as a {@code COUNT} aggregate, avoiding the cost of loading session entities.
     *
     * @param examId  the exam to query
     * @param userIds the user IDs to restrict the query to (typically the current page's users)
     * @return one summary per matching student exam, in unspecified order
     */
    List<ExamStudentDTO.StudentExamSummaryDTO> findSummaryByExamIdAndUserIds(@Param("examId") long examId, @Param("userIds") List<Long> userIds);

    @Query("""
            SELECT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises
            WHERE se.exam.id = :examId
            """)
    Set<StudentExam> findAllWithExercisesByExamId(@Param("examId") long examId);

    @Query("""
            SELECT se
            FROM StudentExam se
                JOIN FETCH se.user
                LEFT JOIN FETCH se.exercises e
                LEFT JOIN FETCH e.exerciseGroup
            WHERE se.exam.id = :examId
                AND se.testRun IS NOT TRUE
                AND (:allStudents = TRUE OR se.user.id IN :studentIds)
            """)
    Set<StudentExam> findAttemptsForScores(long examId, boolean allStudents, Set<Long> studentIds);

    /**
     * @param examId the exam to score
     * @return all regular attempts including their users and exercises
     */
    default Set<StudentExam> findAllWithoutTestRunsWithExercisesByExamId(long examId) {
        return findAttemptsForScores(examId, true, Set.of());
    }

    /**
     * Bulk unregistration also removes attempts without a student. Unlike grading, it must not require an owner.
     *
     * @param examId the exam being cleared
     * @return all regular attempts, including unassigned rows, with the exercises needed for participation removal
     */
    @Query("""
            SELECT se
            FROM StudentExam se
                LEFT JOIN FETCH se.user
                LEFT JOIN FETCH se.exercises
            WHERE se.exam.id = :examId
                AND se.testRun IS NOT TRUE
            """)
    Set<StudentExam> findAllForUnregistrationByExamId(@Param("examId") long examId);

    @Query("""
            SELECT se
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.testRun = TRUE
            """)
    List<StudentExam> findAllTestRunsByExamId(@Param("examId") Long examId);

    /**
     * Lists test runs with their owners' display information in a single query.
     *
     * @param examId the exam whose test runs to list
     * @return the test runs with their optional owners
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.StudentExamDTO(
                se.id, se.workingTime, se.started, se.startedDate, se.submitted, se.submissionDate,
                owner.id, owner.login, owner.firstName, owner.lastName)
            FROM StudentExam se
                LEFT JOIN se.user owner
            WHERE se.exam.id = :examId
                AND se.testRun = TRUE
            """)
    List<StudentExamDTO> findTestRunSummariesByExamId(@Param("examId") long examId);

    @Query("""
            SELECT COUNT(se)
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.testRun = TRUE
            """)
    long countTestRunsByExamId(@Param("examId") Long examId);

    /**
     * Counts the student exams of real exams (no test runs) that contain at least one of the given exercises.
     *
     * @param exerciseIds the ids of the exercises
     * @return the number of student exams
     */
    @Query("""
            SELECT COUNT(DISTINCT se)
            FROM StudentExam se
                JOIN se.exercises ex
            WHERE ex.id IN :exerciseIds
                AND (se.testRun IS NULL OR se.testRun = FALSE)
            """)
    long countRealStudentExamsContainingExercises(@Param("exerciseIds") Collection<Long> exerciseIds);

    @Query("""
            SELECT COUNT(se)
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND (se.started = FALSE OR se.started IS NULL)
                AND se.testRun IS NOT TRUE
            """)
    long countStudentExamsNotStartedByExamIdIgnoreTestRuns(@Param("examId") long examId);

    @Query("""
            SELECT COUNT(se)
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.started = TRUE
                AND se.testRun IS NOT TRUE
            """)
    long countStudentExamsStartedByExamIdIgnoreTestRuns(@Param("examId") long examId);

    @Query("""
            SELECT COUNT(se)
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.submitted = TRUE
                AND se.testRun IS NOT TRUE
            """)
    long countStudentExamsSubmittedByExamIdIgnoreTestRuns(@Param("examId") long examId);

    /**
     * Counts conduction progress in one database snapshot, treating an unset test-run flag as a regular attempt.
     *
     * @param examId the exam whose attempts are counted
     * @return generated, started and submitted counts, excluding only explicit test runs
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.ExamConductionCountsDTO(
                COUNT(se),
                COUNT(CASE WHEN se.started = TRUE THEN 1 ELSE NULL END),
                COUNT(CASE WHEN se.submitted = TRUE THEN 1 ELSE NULL END))
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND (se.testRun = FALSE OR se.testRun IS NULL)
            """)
    ExamConductionCountsDTO countConductionByExamId(@Param("examId") long examId);

    /**
     * Finds all student exams for a user with basic exercise data.
     * This is a simplified query that only fetches the student exam structure needed for grouping and iteration.
     * It might happen that multiple practice exams exist for a combination of userId/examId, that's why we return a set here.
     *
     * @param userId the id of the user
     * @return all student exams for the given user with exercises
     */
    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exam exam
                LEFT JOIN FETCH exam.course
                LEFT JOIN FETCH se.exercises
            WHERE se.user.id = :userId
            """)
    Set<StudentExam> findAllWithExercisesByUserId(@Param("userId") long userId);

    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                LEFT JOIN FETCH se.exercises e
            WHERE se.exam.id = :examId
                AND se.testRun = TRUE
                AND se.user.id = :userId
            """)
    List<StudentExam> findAllTestRunsWithExercisesByExamIdForUser(@Param("examId") Long examId, @Param("userId") Long userId);

    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                JOIN FETCH se.user
                JOIN FETCH se.exam ex
                JOIN FETCH ex.course
            WHERE (se.testRun IS NULL OR se.testRun = FALSE)
                AND se.exam.id = :examId
                AND se.user.id = :userId
            ORDER BY se.createdDate ASC, se.id ASC
            LIMIT 1
            """)
    Optional<StudentExam> findByExamIdAndUserId(@Param("examId") long examId, @Param("userId") long userId);

    /**
     * Reads everything the exam preparation needs to set up the participations of an exam: one row per
     * (student exam, exercise) pair, carrying only identifiers and the student's login.
     * <p>
     * This deliberately replaces loading the exam with its student exams and their exercises. That entity graph repeats
     * the exam row and the full exercise row - problem statement included - once per student exam, so its size grows
     * with students times exercises even though the distinct data does not.
     *
     * Test runs are left out: they set up their own participations when they are created, flagged as test run, and the
     * preparation here would add graded ones alongside them that the test run never reads back. The flag is nullable and
     * only ever set on a test run, so a null has to count as a regular student exam rather than drop it.
     *
     * @param examId the id of the exam
     * @return one row per exercise of every student exam of the exam, test runs excluded
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.StudentExamExerciseStartDTO(studentExam.id, student.id, student.login, exercise.id)
            FROM StudentExam studentExam
                JOIN studentExam.user student
                JOIN studentExam.exercises exercise
            WHERE studentExam.exam.id = :examId
                AND (studentExam.testRun IS NULL OR studentExam.testRun = FALSE)
            ORDER BY studentExam.id, exercise.id
            """)
    List<StudentExamExerciseStartDTO> findExerciseStartDataByExamId(@Param("examId") long examId);

    /**
     * Reads what decides whether a user may read a student exam.
     *
     * @param studentExamId the id of the student exam
     * @return the values, or empty if the student exam does not exist
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.StudentExamAccessDTO(se.id, se.user.id, se.testRun, se.submitted, se.startedDate, se.workingTime,
                new de.tum.cit.aet.artemis.exam.dto.ExamContentScheduleDTO(exam.id, exam.course.id, exam.examMode, exam.startDate, exam.gracePeriod,
                    exam.examSummaryPublicationDate, exam.publishResultsDate))
            FROM StudentExam se
                JOIN se.exam exam
            WHERE se.id = :studentExamId
            """)
    Optional<StudentExamAccessDTO> findAccessById(@Param("studentExamId") long studentExamId);

    /**
     * Reads what decides whether a user may read their latest student exam of an exam, including test runs.
     *
     * @param examId the id of the exam
     * @param userId the id of the user
     * @return the values of the latest student exam, or empty if the user has none
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.StudentExamAccessDTO(se.id, se.user.id, se.testRun, se.submitted, se.startedDate, se.workingTime,
                new de.tum.cit.aet.artemis.exam.dto.ExamContentScheduleDTO(exam.id, exam.course.id, exam.examMode, exam.startDate, exam.gracePeriod,
                    exam.examSummaryPublicationDate, exam.publishResultsDate))
            FROM StudentExam se
                JOIN se.exam exam
            WHERE exam.id = :examId AND se.user.id = :userId
            ORDER BY se.createdDate DESC
            LIMIT 1
            """)
    Optional<StudentExamAccessDTO> findLatestAccessByExamIdAndUserId(@Param("examId") long examId, @Param("userId") long userId);

    /**
     * What deciding a student's exam working period needs, for their newest student exam in an exam.
     * <p>
     * A projection rather than the entity: {@code StudentExam.exam} is a {@code @ManyToOne} and therefore eager, and so
     * is that exam's course and the course's Athena configuration, so reading two booleans off the entity cost four
     * further selects. A student can take a practice exam more than once; the newest attempt is picked by id inside the
     * query, so the database returns one row rather than every attempt for the caller to discard. Test runs are left
     * out: an instructor can hold one next to their own attempt, and it would otherwise decide the working period of
     * that attempt.
     *
     * @param examId the id of the exam
     * @param userId the id of the student
     * @return the values for the student's newest student exam, or empty when they have none
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.StudentExamWorkingPeriodDTO(
                se.submitted, se.testRun, se.started, se.startedDate, se.workingTime)
            FROM StudentExam se
            WHERE se.id = (
                SELECT MAX(se2.id)
                FROM StudentExam se2
                WHERE se2.exam.id = :examId
                    AND se2.user.id = :userId
                    AND (se2.testRun IS NULL OR se2.testRun = FALSE)
            )
            """)
    Optional<StudentExamWorkingPeriodDTO> findNewestWorkingPeriodByExamIdAndUserId(@Param("examId") long examId, @Param("userId") long userId);

    /**
     * Finds which of the given users have a student exam of their own in an exam, ignoring instructor test runs. Only such a student has a working period that a result
     * can be attached to.
     *
     * @param examId  the id of the exam
     * @param userIds the ids of the users to check
     * @return the ids of the given users that have a student exam in the exam
     */
    @Query("""
            SELECT DISTINCT se.user.id
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.user.id IN :userIds
                AND (se.testRun IS NULL OR se.testRun = FALSE)
            """)
    Set<Long> findUserIdsWithStudentExamByExamIdAndUserIdIn(@Param("examId") long examId, @Param("userIds") Collection<Long> userIds);

    /**
     * Finds which of the given users have the exercise in their newest student exam of an exam, ignoring instructor test runs. An earlier attempt of a practice exam does not
     * count, because the exercises of an attempt are assigned to it alone.
     *
     * @param examId     the id of the exam
     * @param exerciseId the id of the exercise
     * @param userIds    the ids of the users to check
     * @return the ids of the given users whose newest student exam contains the exercise
     */
    @Query("""
            SELECT DISTINCT se.user.id
            FROM StudentExam se
                JOIN se.exercises e
            WHERE se.exam.id = :examId
                AND se.user.id IN :userIds
                AND e.id = :exerciseId
                AND se.id = (
                    SELECT MAX(se2.id)
                    FROM StudentExam se2
                    WHERE se2.exam.id = :examId
                        AND se2.user.id = se.user.id
                        AND (se2.testRun IS NULL OR se2.testRun = FALSE)
                )
            """)
    Set<Long> findUserIdsWithExerciseInNewestStudentExam(@Param("examId") long examId, @Param("exerciseId") long exerciseId, @Param("userIds") Collection<Long> userIds);

    /**
     * Retrieves the submission status of a student exam.
     * <p>
     * This query fetches the {@code submitted} status of a {@link StudentExam} for a given student
     * and exam. The result is wrapped in an {@link Optional} to handle cases where no matching
     * record exists.
     * </p>
     * <p>
     * <strong>Note:</strong> This method should not be used for practice exams, as multiple
     * {@link StudentExam} entries may exist for the same student and exam.
     * </p>
     *
     * @param examId The ID of the exam.
     * @param userId The ID of the user (student).
     * @return An {@link Optional} containing {@code true} if the student has submitted the exam,
     *         {@code false} if not, or an empty {@code Optional} if no record is found.
     */
    @Query("""
            SELECT se.submitted
            FROM StudentExam se
            WHERE se.exam.id = :examId
                AND se.user.id = :userId
            """)
    Optional<Boolean> isSubmitted(@Param("examId") long examId, @Param("userId") long userId);

    /**
     * Retrieves the submission status of a student exam.
     * <p>
     * This query fetches the {@code submitted} status of a {@link StudentExam} for a given participation.
     * The result is wrapped in an {@link Optional} to handle cases where no matching
     * record exists.
     * </p>
     *
     * @param participationId The ID of the participation
     * @return An {@link Optional} containing {@code true} if the exam containing the participation was submitted,
     *         {@code false} if not, or an empty {@code Optional} if no record is found.
     */
    @Query("""
            SELECT se.submitted
            FROM StudentExam se
                JOIN se.studentParticipations p
            WHERE p.id = :participationId
            """)
    Optional<Boolean> isSubmitted(@Param("participationId") long participationId);

    /**
     * Checks if any StudentExam exists for the given user (student) id in the given course.
     *
     * @param courseId the id of the course which should have the exam.
     * @param examId   the id of the exam
     * @param userId   the id of the user (student) who may or may not have a StudentExam
     * @return True if the given user id has a matching StudentExam in the given exam and course, else false.
     */
    boolean existsByExam_CourseIdAndExamIdAndUserId(long courseId, long examId, long userId);

    /**
     * The submitted flags of the attempts of a user at a real exam (no test runs) that contain the given exercise.
     * An empty result means the exercise is not part of any student exam of the user.
     *
     * @param examId     the id of the exam
     * @param userId     the id of the user
     * @param exerciseId the id of the exercise
     * @return the submitted flag of each matching attempt
     */
    @Query("""
            SELECT se.submitted
            FROM StudentExam se
                JOIN se.exercises e
            WHERE (se.testRun IS NULL OR se.testRun = FALSE)
                AND se.exam.id = :examId
                AND se.user.id = :userId
                AND e.id = :exerciseId
            """)
    List<Boolean> findSubmittedFlagsOfAttemptsContainingExercise(@Param("examId") long examId, @Param("userId") long userId, @Param("exerciseId") long exerciseId);

    /**
     * Reads the working time of every attempt of the user that contains the exercise, to decide without loading the attempts whether their time is over.
     *
     * @param examId     the id of the exam
     * @param userId     the id of the user
     * @param exerciseId the id of the exercise
     * @return the working time in seconds of each matching attempt
     */
    @Query("""
            SELECT se.workingTime
            FROM StudentExam se
                JOIN se.exercises e
            WHERE (se.testRun IS NULL OR se.testRun = FALSE)
                AND se.exam.id = :examId
                AND se.user.id = :userId
                AND e.id = :exerciseId
            """)
    List<Integer> findWorkingTimesOfAttemptsContainingExercise(@Param("examId") long examId, @Param("userId") long userId, @Param("exerciseId") long exerciseId);

    @Query("""
            SELECT COUNT(studentExam) > 0
            FROM StudentExam studentExam
            WHERE studentExam.id = :studentExamId
                AND studentExam.user.login = :login
            """)
    boolean existsByIdAndUserLogin(@Param("studentExamId") long studentExamId, @Param("login") String login);

    @Query("""
            SELECT COUNT(studentExam) > 0
            FROM StudentExam studentExam
            WHERE studentExam.exam.id = :examId
                AND studentExam.user.login = :login
            """)
    boolean existsByExamIdAndUserLogin(@Param("examId") long examId, @Param("login") String login);

    /**
     * Checks whether an attempt at the exam was started in the half-open interval {@code [from, to)}. Test runs are ignored.
     *
     * @param examId the id of the exam
     * @param from   the inclusive start of the interval
     * @param to     the exclusive end of the interval
     * @return true if at least one attempt was started in the interval
     */
    @Query("""
            SELECT COUNT(studentExam) > 0
            FROM StudentExam studentExam
            WHERE studentExam.exam.id = :examId
                AND studentExam.testRun IS NOT TRUE
                AND studentExam.startedDate >= :from
                AND studentExam.startedDate < :to
            """)
    boolean existsAttemptStartedBetween(@Param("examId") long examId, @Param("from") ZonedDateTime from, @Param("to") ZonedDateTime to);

    /**
     * Reads the exam start and the individual working time that together give the individual end of an exam exercise for a student.
     *
     * @param exerciseId the id of the exam exercise
     * @param userId     the id of the student
     * @return the values, or empty if no student exam of the student contains the exercise
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.StudentExamWritingTimeDTO(se.exam.startDate, se.workingTime)
            FROM StudentExam se
                JOIN se.exercises e
            WHERE (se.testRun = FALSE OR (se.testRun IS NULL AND se.examMode = de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL))
                AND e.id = :exerciseId
                AND se.user.id = :userId
            """)
    Optional<StudentExamWritingTimeDTO> findWritingTimeByExerciseIdAndUserId(@Param("exerciseId") long exerciseId, @Param("userId") long userId);

    @Query("""
            SELECT se.submitted, se.testRun, se.started, se.startedDate, se.workingTime
            FROM StudentExam se
                JOIN se.exercises e
            WHERE (se.testRun = FALSE OR (se.testRun IS NULL AND se.examMode = de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL))
                AND e.id = :exerciseId AND se.user.id = :userId
            """)
    Optional<StudentExamWorkingPeriodDTO> findWorkingPeriodByExerciseIdAndUserId(long exerciseId, long userId);

    @Query("""
            SELECT MAX(se.workingTime)
            FROM StudentExam se
            WHERE se.testRun IS NOT TRUE
                AND se.exam.id = :examId
            """)
    Optional<Integer> findMaxWorkingTimeByExamId(@Param("examId") Long examId);

    @Query("""
            SELECT DISTINCT se.workingTime
            FROM StudentExam se
            WHERE se.testRun IS NOT TRUE
                AND se.exam.id = :examId
            """)
    Set<Integer> findAllDistinctWorkingTimesByExamId(@Param("examId") Long examId);

    /**
     * Get the ids of the users who already have a student exam, without loading the users themselves.
     * <p>
     * The caller only subtracts this set from the registered users, so the entities were never needed.
     *
     * @param examId the exam to query for
     * @return the ids of the users with a student exam
     */
    @Query("""
            SELECT DISTINCT se.user.id
            FROM StudentExam se
            WHERE (se.testRun IS NULL OR se.testRun = FALSE)
                AND se.exam.id = :examId
                AND se.user.id IS NOT NULL
            """)
    Set<Long> findUserIdsWithStudentExamsForExam(@Param("examId") Long examId);

    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                JOIN FETCH se.user
                LEFT JOIN FETCH se.exercises e
                LEFT JOIN FETCH e.exerciseGroup
            WHERE se.exam.id = :examId
                AND se.submitted IS NOT TRUE
                AND se.testRun IS NOT TRUE
            """)
    Set<StudentExam> findAllUnsubmittedWithExercisesByExamId(@Param("examId") Long examId);

    List<StudentExam> findAllByExamId_AndTestRunIsTrue(Long examId);

    @Query("""
            SELECT se.id, se.workingTime, se.started, se.startedDate, se.submitted, se.submissionDate, e.id, e.title, e.examMode, e.workingTime
            FROM StudentExam se
                JOIN se.exam e
            WHERE se.user.id = :userId
                AND e.course.id = :courseId
                AND e.examMode <> de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                AND se.testRun = FALSE
            """)
    List<PracticeAttemptDTO> findPracticeAttempts(@Param("userId") long userId, @Param("courseId") long courseId);

    @Query("""
            SELECT DISTINCT se
            FROM StudentExam se
                JOIN FETCH se.user
                JOIN FETCH se.exam ex
                JOIN FETCH ex.course
            WHERE se.user.id = :userId
                AND se.exam.id = :examId
                AND se.exam.examMode <> de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                AND se.testRun = FALSE
            """)
    List<StudentExam> findStudentExamsForPracticeExamsByUserIdAndExamId(@Param("userId") Long userId, @Param("examId") Long examId);

    /**
     * Reads the same submitted practice attempts as bulk bonus grading, including legacy attempts with no test-run flag.
     * Practice exam access separately looks for unfinished attempts to resume.
     *
     * @param userId the student whose bonus is calculated
     * @param examId the practice exam supplying the bonus
     * @return the student's submitted attempts, excluding instructor test runs
     */
    @Query("""
            SELECT se
            FROM StudentExam se
            WHERE se.user.id = :userId
                AND se.exam.id = :examId
                AND se.submitted = TRUE
                AND se.testRun IS NOT TRUE
            """)
    List<StudentExam> findSubmittedAttemptsForBonus(@Param("userId") long userId, @Param("examId") long examId);

    /**
     * Counts the number of attempts for which the user has reserved an Athena feedback request (see
     * {@link #reserveAthenaFeedbackRequestIfBelowCap}). Because one feedback request fans out to every text/modeling
     * submission in the attempt, each attempt counts as one request regardless of how many exercises the exam contains.
     * The reservation, not the eventual success of the generated feedback, is what is counted: a failed generation still
     * consumes the attempt's slot, so a student cannot retry indefinitely by triggering failures.
     * <p>
     * Test-run attempts of an instructor and practice-exam attempts of a student form separate buckets, selected by
     * {@code testRun}, so an instructor's test runs never eat into the cap of their own practice-exam attempts.
     *
     * @param userId  the id of the user
     * @param examId  the id of the exam
     * @param testRun whether test-run attempts (true) or regular attempts (false) should be counted
     * @return the number of distinct attempts that reserved an Athena feedback request
     */
    @Query("""
            SELECT COUNT(se)
            FROM StudentExam se
            WHERE se.user.id = :userId
                AND se.exam.id = :examId
                AND se.testRun = :testRun
                AND se.athenaFeedbackRequestedDate IS NOT NULL
            """)
    long countAttemptsWithAthenaFeedbackRequestedByUserIdAndExamId(@Param("userId") Long userId, @Param("examId") Long examId, @Param("testRun") boolean testRun);

    /**
     * Locks all of this user's attempts of the requested kind (test run or not) for the given exam with a pessimistic
     * write lock, so that the cap check and reservation performed by the caller (see
     * {@code StudentExamAthenaFeedbackService}) serialize against any other transaction trying to do the same for this
     * user/exam. A plain "count reserved attempts, then update the target row" sequence does not provide this
     * guarantee: under READ COMMITTED, two concurrent transactions reserving <em>different</em> attempts each take
     * their own row lock, so both can read the same pre-reservation count and both succeed, overshooting the cap.
     * Locking every candidate row up front forces the second transaction to block until the first commits, so it then
     * recounts with the first transaction's reservation visible.
     *
     * @param userId  the id of the user whose attempts should be locked
     * @param examId  the id of the exam the attempts belong to
     * @param testRun whether test-run attempts (true) or regular attempts (false) should be locked
     * @return the locked attempts, including their current {@code athenaFeedbackRequestedDate}
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT se
            FROM StudentExam se
            WHERE se.user.id = :userId
                AND se.exam.id = :examId
                AND se.testRun = :testRun
            """)
    List<StudentExam> findStudentExamAttemptsForAthenaFeedbackReservationWithPessimisticWriteLock(@Param("userId") Long userId, @Param("examId") Long examId,
            @Param("testRun") boolean testRun);

    /**
     * Atomically reserves this practice-exam attempt's slot against the cross-attempt Athena feedback request cap: sets
     * {@code athenaFeedbackRequestedDate} only if it is not already set for this attempt AND the number of attempts this
     * user has already reserved for this exam is below {@code cap}. Every candidate attempt is pessimistically locked
     * (see {@link #findStudentExamAttemptsForAthenaFeedbackReservationWithPessimisticWriteLock}) before counting, so a
     * concurrent call for a <em>different</em> attempt of the same user/exam blocks until this transaction commits,
     * rather than reading a stale pre-reservation count and also succeeding past the cap.
     *
     * @param studentExamId the id of the attempt to reserve
     * @param userId        the id of the user the attempt belongs to
     * @param examId        the id of the exam the attempt belongs to
     * @param testRun       whether the attempt is a test run, which is capped separately from regular attempts
     * @param requestedDate the timestamp to record as the reservation time
     * @param cap           the maximum number of reserved attempts allowed for this user/exam
     * @return the number of rows updated: 1 if the reservation succeeded, 0 if the attempt was already reserved or the cap was reached
     */
    @Transactional // ok because of pessimistic locking combined with a conditional write
    default int reserveAthenaFeedbackRequestIfBelowCap(Long studentExamId, Long userId, Long examId, boolean testRun, ZonedDateTime requestedDate, int cap) {
        List<StudentExam> lockedAttempts = findStudentExamAttemptsForAthenaFeedbackReservationWithPessimisticWriteLock(userId, examId, testRun);
        long alreadyReserved = lockedAttempts.stream().filter(attempt -> attempt.getAthenaFeedbackRequestedDate() != null).count();
        if (alreadyReserved >= cap) {
            return 0;
        }
        StudentExam targetAttempt = getValueElseThrow(lockedAttempts.stream().filter(attempt -> attempt.getId().equals(studentExamId)).findFirst(), studentExamId);
        if (targetAttempt.getAthenaFeedbackRequestedDate() != null) {
            return 0;
        }
        targetAttempt.setAthenaFeedbackRequestedDate(requestedDate);
        save(targetAttempt);
        return 1;
    }

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentExam s
            SET s.submitted = TRUE,
                s.submissionDate = :submissionDate
            WHERE s.id = :studentExamId
            """)
    void submitStudentExam(@Param("studentExamId") Long studentExamId, @Param("submissionDate") ZonedDateTime submissionDate);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentExam s
            SET s.started = TRUE,
                s.startedDate = :startedDate
            WHERE s.id = :studentExamId
            """)
    void startStudentExam(@Param("studentExamId") Long studentExamId, @Param("startedDate") ZonedDateTime startedDate);

    /**
     * Marks a student exam as submitted, unless it is submitted already.
     *
     * @param studentExamId  the id of the student exam
     * @param submissionDate the submission date to store
     * @param modifiedBy     who changed the student exam, which saving the entity would record through auditing
     * @param modifiedAt     when the student exam was changed
     * @return the number of updated rows, zero if the student exam is already submitted or does not exist
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentExam s
            SET s.submitted = TRUE,
                s.submissionDate = :submissionDate,
                s.lastModifiedBy = :modifiedBy,
                s.lastModifiedDate = :modifiedAt
            WHERE s.id = :studentExamId
                AND (s.submitted IS NULL OR s.submitted = FALSE)
            """)
    int submitStudentExamIfNotSubmitted(@Param("studentExamId") long studentExamId, @Param("submissionDate") ZonedDateTime submissionDate, @Param("modifiedBy") String modifiedBy,
            @Param("modifiedAt") Instant modifiedAt);

    /**
     * Marks a submitted student exam as not submitted and removes its submission date.
     *
     * @param studentExamId the id of the student exam
     * @param modifiedBy    who changed the student exam, which saving the entity would record through auditing
     * @param modifiedAt    when the student exam was changed
     * @return the number of updated rows, zero if the student exam is not submitted or does not exist
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentExam s
            SET s.submitted = FALSE,
                s.submissionDate = NULL,
                s.lastModifiedBy = :modifiedBy,
                s.lastModifiedDate = :modifiedAt
            WHERE s.id = :studentExamId
                AND s.submitted = TRUE
            """)
    int unsubmitStudentExam(@Param("studentExamId") long studentExamId, @Param("modifiedBy") String modifiedBy, @Param("modifiedAt") Instant modifiedAt);

    /**
     * Sets the working time of one student exam.
     *
     * @param studentExamId the id of the student exam
     * @param workingTime   the new working time in seconds
     * @param modifiedBy    who changed the student exam, which saving the entity would record through auditing
     * @param modifiedAt    when the student exam was changed
     * @return the number of updated rows, zero if the student exam does not exist
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentExam s
            SET s.workingTime = :workingTime,
                s.lastModifiedBy = :modifiedBy,
                s.lastModifiedDate = :modifiedAt
            WHERE s.id = :studentExamId
            """)
    int updateWorkingTime(@Param("studentExamId") long studentExamId, @Param("workingTime") int workingTime, @Param("modifiedBy") String modifiedBy,
            @Param("modifiedAt") Instant modifiedAt);

    /**
     * Rescales the working times of student exams to a new exam duration, based on the working times stored at that moment.
     * The result is rounded half up, exactly like in {@code ExamDateService.projectWorkingTimeAfterDurationChange}. ROUND is not used,
     * because PostgreSQL rounds a double precision value half to even. A working time without an extension follows the duration, also if the original duration is zero.
     *
     * @param studentExamIds   the ids of the student exams that existed before the exam was changed, later ones already have the new duration
     * @param originalDuration the exam duration in seconds before the change
     * @param newDuration      the exam duration in seconds after the change
     * @param modifiedBy       who changed the student exam, which saving the entity would record through auditing
     * @param modifiedAt       when the student exam was changed
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentExam s
            SET s.workingTime = CASE
                    WHEN s.workingTime = :originalDuration THEN :newDuration
                    ELSE CAST(FLOOR(s.workingTime * 1.0 * :newDuration / :originalDuration + 0.5) AS Integer)
                END,
                s.lastModifiedBy = :modifiedBy,
                s.lastModifiedDate = :modifiedAt
            WHERE s.id IN :studentExamIds
            """)
    void rescaleWorkingTimes(@Param("studentExamIds") Collection<Long> studentExamIds, @Param("originalDuration") int originalDuration, @Param("newDuration") int newDuration,
            @Param("modifiedBy") String modifiedBy, @Param("modifiedAt") Instant modifiedAt);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.StudentExamIdAndWorkingTimeDTO(s.id, s.workingTime)
            FROM StudentExam s
            WHERE s.exam.id = :examId
            """)
    List<StudentExamIdAndWorkingTimeDTO> findIdsAndWorkingTimesByExamId(@Param("examId") long examId);

    /**
     * Deletes all student exams for a given exam (excluding test runs).
     * Used during exam reset to remove all student participation data.
     * Note: This operation cascades to related entities through JPA cascade rules.
     *
     * @param examId the ID of the exam whose student exams should be deleted
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM StudentExam se
            WHERE se.exam.id = :examId AND se.testRun IS NOT TRUE
            """)
    void deleteAllByExamId(@Param("examId") long examId);

    /**
     * Get one student exam by id with exercises.
     *
     * @param studentExamId the id of the student exam
     * @return the student exam with exercises
     */
    @NonNull
    default StudentExam findByIdWithExercisesElseThrow(Long studentExamId) {
        return getValueElseThrow(findWithExercisesById(studentExamId), studentExamId);
    }

    @NonNull
    default StudentExam findByIdWithExercisesAndStudentParticipationsElseThrow(Long studentExamId) {
        return getValueElseThrow(findWithExercisesAndStudentParticipationsById(studentExamId));
    }

    /**
     * Generates random exams for each of the given users and saves them.
     * <p>
     * The {@link User} on each generated student exam is an id-only reference: only the foreign key is written on this
     * path, and loading the full user cost one select per student. No field other than the id is populated, so a caller
     * that needs the login, name or any other attribute has to load the users itself.
     *
     * @param exam    exam for which the individual student exams will be generated
     * @param userIds ids of the users for which the individual exams will be generated
     * @return List of StudentExams generated for the given users, each carrying an id-only {@link User}
     */
    default List<StudentExam> createRandomStudentExams(Exam exam, Set<Long> userIds) {
        List<StudentExam> studentExams = new ArrayList<>();

        // In case the total number of exercises in the exam is not set by the instructor
        if (exam.getNumberOfExercisesInExam() == null) {
            throw new EntityNotFoundException("The number of exercises in the exam " + exam.getId() + " does not exist");
        }
        var exerciseGroups = exam.getExerciseGroups();
        long numberOfOptionalExercises = exam.getNumberOfExercisesInExam() - exerciseGroups.stream().filter(ExerciseGroup::getIsMandatory).count();

        // Determine the default working time by computing the duration between start and end date of the exam
        int defaultWorkingTime = exam.getWorkingTime();

        // Prepare indices of mandatory and optional exercise groups to preserve order of exercise groups
        List<Integer> indicesOfMandatoryExerciseGroups = new ArrayList<>();
        List<Integer> indicesOfOptionalExerciseGroups = new ArrayList<>();
        for (int i = 0; i < exerciseGroups.size(); i++) {
            if (Boolean.TRUE.equals(exerciseGroups.get(i).getIsMandatory())) {
                indicesOfMandatoryExerciseGroups.add(i);
            }
            else {
                indicesOfOptionalExerciseGroups.add(i);
            }
        }

        for (Long userId : userIds) {
            // Create one student exam per user
            StudentExam studentExam = new StudentExam();

            studentExam.setWorkingTime(defaultWorkingTime);
            studentExam.setExam(exam);
            // Only the foreign key is written here, so the id is all this needs. Loading the User to set it cost a
            // select per student, and nothing on this path reads anything else from it.
            studentExam.setUser(new User(userId));
            studentExam.setSubmitted(false);
            studentExam.setTestRun(false);

            // Add a random exercise for each exercise group if the index of the exercise group is in assembledIndices
            List<Integer> assembledIndices = assembleIndicesListWithRandomSelection(indicesOfMandatoryExerciseGroups, indicesOfOptionalExerciseGroups, numberOfOptionalExercises);
            for (Integer index : assembledIndices) {
                // We get one random exercise from all preselected exercise groups
                studentExam.addExercise(selectRandomExercise(exerciseGroups.get(index)));
            }

            // Apply random exercise order
            if (Boolean.TRUE.equals(exam.getRandomizeExerciseOrder())) {
                Collections.shuffle(studentExam.getExercises());
            }

            studentExams.add(studentExam);
        }
        studentExams = saveAll(studentExams);
        return studentExams;
    }

    private List<Integer> assembleIndicesListWithRandomSelection(List<Integer> mandatoryIndices, List<Integer> optionalIndices, Long numberOfOptionalExercises) {
        // Add all mandatory indices
        List<Integer> indices = new ArrayList<>(mandatoryIndices);

        // Add as many optional indices as numberOfOptionalExercises
        if (numberOfOptionalExercises > 0) {
            Collections.shuffle(optionalIndices);
            indices.addAll(optionalIndices.stream().limit(numberOfOptionalExercises).toList());
        }

        // Sort the indices to preserve the original order
        indices.sort(Comparator.naturalOrder());
        return indices;
    }

    private Exercise selectRandomExercise(ExerciseGroup exerciseGroup) {
        List<Exercise> exercises = new ArrayList<>(exerciseGroup.getExercises());
        int randomIndex = RandomUtil.nextInt(exercises.size());
        return exercises.get(randomIndex);
    }

    /**
     * Returns the IDs of non-practice exams where the given user has a (non-test-run) StudentExam,
     * scoped to the given course IDs. Used by global search to restrict exam visibility to
     * registered students.
     *
     * @param userId    the id of the user
     * @param courseIds the course IDs to scope the query to
     * @return set of exam IDs where the user is registered
     */
    @Query("""
            SELECT DISTINCT se.exam.id
            FROM StudentExam se
            WHERE se.user.id = :userId
                AND se.testRun IS NOT TRUE
                AND se.exam.examMode = de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                AND se.exam.course.id IN :courseIds
            """)
    Set<Long> findRegisteredNonPracticeExamIdsByUserIdAndCourseIds(@Param("userId") long userId, @Param("courseIds") Collection<Long> courseIds);

    /**
     * Returns the IDs of exercises assigned to the given user's (non-test-run) StudentExams,
     * scoped to the given course IDs. Used by global search to restrict exam exercise
     * visibility to exercises included in the student's individual exam. Only exams that withhold no content are covered: exams that are not real ones, and
     * real exams without a later date for the submission overview or whose overview or results are already visible.
     *
     * @param userId    the id of the user
     * @param courseIds the course IDs to scope the query to
     * @param now       the current time
     * @return set of exercise IDs assigned to the user's student exams
     */
    @Query("""
            SELECT DISTINCT e.id
            FROM StudentExam se
                JOIN se.exercises e
            WHERE se.user.id = :userId
                AND se.testRun IS NOT TRUE
                AND se.exam.course.id IN :courseIds
                AND (
                    se.exam.examMode <> de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                    OR se.exam.examSummaryPublicationDate IS NULL
                    OR se.exam.examSummaryPublicationDate < :now
                    OR se.exam.publishResultsDate < :now
                )
            """)
    Set<Long> findAssignedExamExerciseIdsOfExamsThatWithholdNoContent(@Param("userId") long userId, @Param("courseIds") Collection<Long> courseIds,
            @Param("now") ZonedDateTime now);

    /**
     * Returns the exercises of the user's attempts that were not handed in, for real exams whose submission overview is not visible yet.
     *
     * @param userId    the id of the user
     * @param courseIds the course IDs to scope the query to
     * @param now       the current time
     * @return the exercises with the timing of their attempt
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.AssignedExamExerciseTimingDTO(e.id, se.workingTime, se.exam.startDate, se.exam.gracePeriod)
            FROM StudentExam se
                JOIN se.exercises e
            WHERE se.user.id = :userId
                AND se.testRun IS NOT TRUE
                AND se.exam.course.id IN :courseIds
                AND se.exam.examMode = de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                AND se.exam.examSummaryPublicationDate >= :now
                AND (se.exam.publishResultsDate IS NULL OR se.exam.publishResultsDate >= :now)
                AND (se.submitted IS NULL OR se.submitted = FALSE)
            """)
    List<AssignedExamExerciseTimingDTO> findAssignedExamExerciseTimingsOfOpenAttemptsInExamsThatWithholdContent(@Param("userId") long userId,
            @Param("courseIds") Collection<Long> courseIds, @Param("now") ZonedDateTime now);

    /**
     * Returns the IDs of the exercises of the user's attempts whose content the user may currently read, see
     * {@link #findAssignedExamExerciseIdsOfExamsThatWithholdNoContent}: in a real exam with a later date for the submission overview, only the exercises of an attempt
     * that was not handed in and whose working time including the grace period is still running.
     *
     * @param userId    the id of the user
     * @param courseIds the course IDs to scope the query to
     * @param now       the current time
     * @return set of exercise IDs assigned to the user's student exams
     */
    default Set<Long> findAssignedExamExerciseIdsByUserIdAndCourseIds(long userId, Collection<Long> courseIds, ZonedDateTime now) {
        Set<Long> exerciseIds = new HashSet<>(findAssignedExamExerciseIdsOfExamsThatWithholdNoContent(userId, courseIds, now));
        findAssignedExamExerciseTimingsOfOpenAttemptsInExamsThatWithholdContent(userId, courseIds, now).stream().filter(timing -> timing.isWorkingTimeRunning(now))
                .map(AssignedExamExerciseTimingDTO::exerciseId).forEach(exerciseIds::add);
        return exerciseIds;
    }

    /**
     * Gets the longest working time of the exam with the given id
     *
     * @param examId the id of the exam
     * @return number longest working time of the exam
     */
    @Query("""
            SELECT MAX(se.workingTime)
            FROM StudentExam se
                JOIN se.exam e
            WHERE e.id = :examId
            """)
    Integer findLongestWorkingTimeForExam(@Param("examId") Long examId);

    /**
     * The student exams whose summaries belong into the archive of an exam: all that were started or submitted, without test runs. Only the ids, because an exam can have
     * thousands of them and each is loaded on its own.
     *
     * @param examId the id of the exam
     * @return the ids in ascending order
     */
    @Query("""
            SELECT studentExam.id
            FROM StudentExam studentExam
            WHERE studentExam.exam.id = :examId
                AND (studentExam.testRun IS NULL OR studentExam.testRun = FALSE)
                AND (studentExam.started = TRUE OR studentExam.submitted = TRUE)
            ORDER BY studentExam.id
            """)
    List<Long> findIdsForSummaryArchive(@Param("examId") long examId);

    @Query("""
            SELECT se.id, se.examMode, se.submitted, u.id, u.firstName, u.lastName, u.login, u.email, u.registrationNumber, e.id
            FROM StudentExam se
                JOIN se.user u
                LEFT JOIN se.exercises e
            WHERE se.exam.id = :examId
                AND se.testRun IS NOT TRUE
            ORDER BY se.id, INDEX(e)
            """)
    List<ExamScoreAssignmentDTO> findScoreAssignments(long examId);

}
