package de.tum.cit.aet.artemis.plagiarism.repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.LockModeType;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseDetailDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseOverviewDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismSubmissionForCaseDTO;

/**
 * Spring Data JPA repository for the PlagiarismCase entity.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@Repository
public interface PlagiarismCaseRepository extends ArtemisJpaRepository<PlagiarismCase, Long> {

    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN FETCH plagiarismCase.post
                LEFT JOIN FETCH plagiarismCase.plagiarismSubmissions plagiarismSubmission
            WHERE plagiarismCase.student.login = :studentLogin
                AND plagiarismCase.exercise.id = :exerciseId
            """)
    Optional<PlagiarismCase> findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(@Param("studentLogin") String studentLogin, @Param("exerciseId") Long exerciseId);

    /**
     * Finds all plagiarism cases (with their submissions eagerly loaded) whose course ended before the given date. The
     * relevant course is reached directly for course exercises and via the exam for exam exercises, so exam plagiarism
     * cases (which are just as grade-relevant) are included in the retention cleanup rather than being retained forever.
     * Used by the data-privacy cleanup to remove plagiarism cases once their retention period elapsed.
     *
     * @param endDateBefore only cases of courses that ended strictly before this are returned
     * @return the matching plagiarism cases with their submissions initialized
     */
    @Query("""
            SELECT DISTINCT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN FETCH plagiarismCase.plagiarismSubmissions
                JOIN plagiarismCase.exercise exercise
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN exam.course examCourse
            WHERE COALESCE(course.endDate, examCourse.endDate) < :endDateBefore
            """)
    List<PlagiarismCase> findWithSubmissionsByCourseEndDateBefore(@Param("endDateBefore") ZonedDateTime endDateBefore);

    /**
     * Counts the plagiarism cases whose course ended before the given date (course exercises via their course, exam
     * exercises via their exam's course).
     *
     * @param endDateBefore only cases of courses that ended strictly before this are counted
     * @return the number of matching plagiarism cases
     */
    @Query("""
            SELECT COUNT(DISTINCT plagiarismCase)
            FROM PlagiarismCase plagiarismCase
                JOIN plagiarismCase.exercise exercise
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN exam.course examCourse
            WHERE COALESCE(course.endDate, examCourse.endDate) < :endDateBefore
            """)
    int countByCourseEndDateBefore(@Param("endDateBefore") ZonedDateTime endDateBefore);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseOverviewDTO(
                plagiarismCase.id,
                new de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseExerciseDTO(
                    exercise.id,
                    exercise.title,
                    exercise.shortName,
                    TYPE(exercise),
                    exercise.dueDate,
                    COALESCE(course.id, examCourse.id),
                    COALESCE(course.title, examCourse.title),
                    exam.id,
                    exam.title,
                    plagiarismDetectionConfig.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod
                ),
                student.id,
                student.login,
                student.firstName,
                student.lastName,
                post.id,
                post.creationDate,
                CASE WHEN EXISTS (
                    SELECT 1
                    FROM AnswerPost studentAnswer
                    WHERE studentAnswer.post = post
                        AND studentAnswer.author = student
                ) THEN TRUE ELSE FALSE END,
                plagiarismCase.verdict,
                plagiarismCase.verdictDate,
                verdictBy.id,
                verdictBy.login,
                verdictBy.firstName,
                verdictBy.lastName,
                (
                    SELECT COUNT(plagiarismSubmission.id)
                    FROM PlagiarismSubmission plagiarismSubmission
                    WHERE plagiarismSubmission.plagiarismCase = plagiarismCase
                ),
                plagiarismCase.createdByContinuousPlagiarismControl
            )
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.student student
                LEFT JOIN plagiarismCase.verdictBy verdictBy
                LEFT JOIN plagiarismCase.exercise exercise
                LEFT JOIN PlagiarismDetectionConfig plagiarismDetectionConfig ON plagiarismDetectionConfig.exercise = exercise
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN exam.course examCourse
                LEFT JOIN plagiarismCase.post post
            WHERE exercise.course.id = :courseId
            """)
    List<PlagiarismCaseOverviewDTO> findOverviewDtosByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseOverviewDTO(
                plagiarismCase.id,
                new de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseExerciseDTO(
                    exercise.id,
                    exercise.title,
                    exercise.shortName,
                    TYPE(exercise),
                    exercise.dueDate,
                    COALESCE(course.id, examCourse.id),
                    COALESCE(course.title, examCourse.title),
                    exam.id,
                    exam.title,
                    plagiarismDetectionConfig.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod
                ),
                student.id,
                student.login,
                student.firstName,
                student.lastName,
                post.id,
                post.creationDate,
                CASE WHEN EXISTS (
                    SELECT 1
                    FROM AnswerPost studentAnswer
                    WHERE studentAnswer.post = post
                        AND studentAnswer.author = student
                ) THEN TRUE ELSE FALSE END,
                plagiarismCase.verdict,
                plagiarismCase.verdictDate,
                verdictBy.id,
                verdictBy.login,
                verdictBy.firstName,
                verdictBy.lastName,
                (
                    SELECT COUNT(plagiarismSubmission.id)
                    FROM PlagiarismSubmission plagiarismSubmission
                    WHERE plagiarismSubmission.plagiarismCase = plagiarismCase
                ),
                plagiarismCase.createdByContinuousPlagiarismControl
            )
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.student student
                LEFT JOIN plagiarismCase.verdictBy verdictBy
                LEFT JOIN plagiarismCase.exercise exercise
                LEFT JOIN PlagiarismDetectionConfig plagiarismDetectionConfig ON plagiarismDetectionConfig.exercise = exercise
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN exam.course examCourse
                LEFT JOIN plagiarismCase.post post
            WHERE exam.id = :examId
            """)
    List<PlagiarismCaseOverviewDTO> findOverviewDtosByExamId(@Param("examId") Long examId);

    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN FETCH plagiarismCase.post p
            WHERE plagiarismCase.exercise.id = :exerciseId
                AND plagiarismCase.student.id = :userId
                AND p.id IS NOT NULL
            """)
    Optional<PlagiarismCase> findByStudentIdAndExerciseIdWithPost(@Param("userId") Long userId, @Param("exerciseId") Long exerciseId);

    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.team.students teamStudent
                LEFT JOIN FETCH plagiarismCase.post p
                LEFT JOIN FETCH p.answers
            WHERE plagiarismCase.exercise.id = :exerciseId
                AND (plagiarismCase.student.id = :userId OR teamStudent.id = :userId)
                AND p.id IS NOT NULL
            """)
    Optional<PlagiarismCase> findByStudentIdAndExerciseIdWithPostAndAnswerPost(@Param("userId") Long userId, @Param("exerciseId") Long exerciseId);

    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
            WHERE plagiarismCase.exercise.exerciseGroup.exam.id = :examId
            """)
    List<PlagiarismCase> findByExamId(@Param("examId") Long examId);

    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
            WHERE plagiarismCase.exercise.exerciseGroup.exam.id = :examId
                AND plagiarismCase.student.id = :studentId
            """)
    List<PlagiarismCase> findByExamIdAndStudentId(@Param("examId") Long examId, @Param("studentId") Long studentId);

    // The left join fetches are done on ManyToOne relationships to avoid that Hibernate fetches
    @Query("""
            SELECT DISTINCT p
            FROM PlagiarismCase p
                LEFT JOIN FETCH p.student
                LEFT JOIN FETCH p.exercise
                LEFT JOIN FETCH p.team
                LEFT JOIN FETCH p.post
            WHERE p.exercise.course.id = :courseId
            """)
    List<PlagiarismCase> findByCourseId(@Param("courseId") Long courseId);

    /**
     * Projects the plagiarism fields that affect the course scores of all students in a course, like {@link #findScoreInformationByStudentIdAndExerciseIds} for one student.
     * Team cases are resolved to one entry per team member; a team case without members has no affected student and is left out.
     *
     * @param courseId the course whose exercises are looked at
     * @return the score-relevant plagiarism cases of the course exercises
     */
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO(
                COALESCE(plagiarismCase.student.id, teamStudent.id),
                plagiarismCase.exercise.id,
                plagiarismCase.verdict,
                plagiarismCase.verdictPointDeduction)
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.team.students teamStudent
            WHERE plagiarismCase.exercise.course.id = :courseId
                AND (plagiarismCase.student IS NOT NULL OR teamStudent.id IS NOT NULL)
            """)
    List<PlagiarismCaseScoreDTO> findScoreInformationByCourseId(@Param("courseId") long courseId);

    /**
     * The plagiarism cases affecting one student in a course, including those attached to their team.
     * <p>
     * Fetches the team and its members for the same reason as {@link #findByStudentIdAndExerciseIds}: consumers resolve
     * a team case through {@code PlagiarismCase#getStudents()}, which walks {@code team.students}. The filtering join
     * is kept separate from the fetch joins so that restricting to the requesting user cannot truncate the fetched
     * membership.
     *
     * @param courseId  the course to look in
     * @param studentId the student whose cases are wanted
     * @return the student's plagiarism cases, individual and team
     */
    @Query("""
            SELECT DISTINCT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.team.students filterStudent
                LEFT JOIN FETCH plagiarismCase.team fetchedTeam
                LEFT JOIN FETCH fetchedTeam.students
            WHERE plagiarismCase.exercise.course.id = :courseId
                AND (plagiarismCase.student.id = :studentId OR filterStudent.id = :studentId)
            """)
    List<PlagiarismCase> findByCourseIdAndStudentId(@Param("courseId") Long courseId, @Param("studentId") Long studentId);

    /**
     * The plagiarism cases affecting one student in the given exercises, including those attached to their team.
     * <p>
     * The team and its members are fetched, not merely joined: consumers resolve a team case to its members through
     * {@code PlagiarismCase#getStudents()}, which walks {@code team.students} and would otherwise fail outside a
     * session. The filtering join is kept separate from the fetch joins so that restricting to the requesting user
     * cannot truncate the fetched membership.
     *
     * @param userId      the student whose cases are wanted
     * @param exerciseIds the exercises to look in
     * @return the student's plagiarism cases, individual and team
     */
    @Query("""
            SELECT DISTINCT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.team.students filterStudent
                LEFT JOIN FETCH plagiarismCase.team fetchedTeam
                LEFT JOIN FETCH fetchedTeam.students
            WHERE plagiarismCase.exercise.id IN :exerciseIds
                AND (plagiarismCase.student.id = :userId OR filterStudent.id = :userId)
            """)
    List<PlagiarismCase> findByStudentIdAndExerciseIds(@Param("userId") Long userId, @Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Projects only the plagiarism fields that affect one student's course score. Team cases are resolved to the
     * requesting team member in the query, so the calculator receives the same shape for individual and team exercises.
     *
     * @param userId      the requesting student
     * @param exerciseIds the visible course exercises
     * @return score-relevant plagiarism cases for the student
     */
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO(
                COALESCE(plagiarismCase.student.id, teamStudent.id),
                plagiarismCase.exercise.id,
                plagiarismCase.verdict,
                plagiarismCase.verdictPointDeduction)
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.team.students teamStudent
            WHERE plagiarismCase.exercise.id IN :exerciseIds
                AND (plagiarismCase.student.id = :userId OR teamStudent.id = :userId)
            """)
    List<PlagiarismCaseScoreDTO> findScoreInformationByStudentIdAndExerciseIds(@Param("userId") long userId, @Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT DISTINCT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN FETCH plagiarismCase.post p
            WHERE plagiarismCase.exercise.id IN :exerciseIds
                AND plagiarismCase.student.id = :userId
                AND p.id IS NOT NULL
            """)
    List<PlagiarismCase> findByStudentIdAndExerciseIdsWithPost(@Param("userId") Long userId, @Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN FETCH plagiarismCase.plagiarismSubmissions plagiarismSubmissions
            WHERE plagiarismCase.id = :plagiarismCaseId
            """)
    Optional<PlagiarismCase> findByIdWithPlagiarismSubmissions(@Param("plagiarismCaseId") long plagiarismCaseId);

    @Query("""
            SELECT COALESCE(course.id, examCourse.id)
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.exercise exercise
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN exam.course examCourse
            WHERE plagiarismCase.id = :plagiarismCaseId
            """)
    Optional<Long> findCourseIdById(@Param("plagiarismCaseId") long plagiarismCaseId);

    /**
     * Checks whether the user is the student a plagiarism case is about, or a member of the team it is about.
     *
     * @param plagiarismCaseId the id of the plagiarism case
     * @param login            the login of the user
     * @return true if the case is about the user or the user's team
     */
    @Query("""
            SELECT COUNT(plagiarismCase) > 0
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.student student
                LEFT JOIN plagiarismCase.team team
                LEFT JOIN team.students teamStudent
            WHERE plagiarismCase.id = :plagiarismCaseId
                AND (student.login = :login OR teamStudent.login = :login)
            """)
    boolean existsByIdAndStudentOrTeamMemberLogin(@Param("plagiarismCaseId") long plagiarismCaseId, @Param("login") String login);

    /**
     * Checks whether the user is the student, or a member of the team, of a plagiarism case that has been communicated by a post and that contains a submission of the
     * given comparison.
     *
     * @param comparisonId the id of the plagiarism comparison
     * @param login        the login of the user
     * @return true if such a communicated case exists
     */
    @Query("""
            SELECT COUNT(plagiarismCase) > 0
            FROM PlagiarismCase plagiarismCase
                JOIN plagiarismCase.post post
                JOIN plagiarismCase.plagiarismSubmissions plagiarismSubmission
                LEFT JOIN plagiarismCase.student student
                LEFT JOIN plagiarismCase.team team
                LEFT JOIN team.students teamStudent
            WHERE plagiarismSubmission.plagiarismComparison.id = :comparisonId
                AND (student.login = :login OR teamStudent.login = :login)
            """)
    boolean existsCommunicatedCaseForComparisonAndUser(@Param("comparisonId") long comparisonId, @Param("login") String login);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseDetailDTO(
                plagiarismCase.id,
                new de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseExerciseDTO(
                    exercise.id,
                    exercise.title,
                    exercise.shortName,
                    TYPE(exercise),
                    exercise.dueDate,
                    COALESCE(course.id, examCourse.id),
                    COALESCE(course.title, examCourse.title),
                    exam.id,
                    exam.title,
                    plagiarismDetectionConfig.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod
                ),
                student.id,
                student.login,
                student.firstName,
                student.lastName,
                post.id,
                post.creationDate,
                plagiarismCase.verdict,
                plagiarismCase.verdictDate,
                verdictBy.id,
                verdictBy.login,
                verdictBy.firstName,
                verdictBy.lastName,
                (
                    SELECT COUNT(plagiarismSubmission.id)
                    FROM PlagiarismSubmission plagiarismSubmission
                    WHERE plagiarismSubmission.plagiarismCase = plagiarismCase
                ),
                plagiarismCase.createdByContinuousPlagiarismControl,
                plagiarismCase.verdictMessage,
                plagiarismCase.verdictPointDeduction
            )
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.student student
                LEFT JOIN plagiarismCase.verdictBy verdictBy
                LEFT JOIN plagiarismCase.exercise exercise
                LEFT JOIN PlagiarismDetectionConfig plagiarismDetectionConfig ON plagiarismDetectionConfig.exercise = exercise
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN exam.course examCourse
                LEFT JOIN plagiarismCase.post post
            WHERE plagiarismCase.id = :plagiarismCaseId
            """)
    Optional<PlagiarismCaseDetailDTO> findDetailDtoById(@Param("plagiarismCaseId") long plagiarismCaseId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismSubmissionForCaseDTO(
                plagiarismSubmission.id,
                plagiarismSubmission.submissionId,
                plagiarismSubmission.studentLogin,
                plagiarismSubmission.size,
                plagiarismSubmission.score,
                new de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonSummaryDTO(
                    plagiarismComparison.id,
                    plagiarismComparison.similarity,
                    plagiarismComparison.status
                )
            )
            FROM PlagiarismSubmission plagiarismSubmission
                JOIN plagiarismSubmission.plagiarismComparison plagiarismComparison
            WHERE plagiarismSubmission.plagiarismCase.id = :plagiarismCaseId
            """)
    List<PlagiarismSubmissionForCaseDTO> findSubmissionDtosByPlagiarismCaseId(@Param("plagiarismCaseId") long plagiarismCaseId);

    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN FETCH plagiarismCase.plagiarismSubmissions plagiarismSubmissions
            WHERE plagiarismCase.exercise.id = :exerciseId
                AND plagiarismCase.createdByContinuousPlagiarismControl = TRUE
            """)
    List<PlagiarismCase> findAllCreatedByContinuousPlagiarismControlByExerciseIdWithPlagiarismSubmissions(@Param("exerciseId") long exerciseId);

    default PlagiarismCase findByIdWithPlagiarismSubmissionsElseThrow(long plagiarismCaseId) {
        return getValueElseThrow(findByIdWithPlagiarismSubmissions(plagiarismCaseId), plagiarismCaseId);
    }

    default Long findCourseIdByIdElseThrow(long plagiarismCaseId) {
        return getArbitraryValueElseThrow(findCourseIdById(plagiarismCaseId), String.valueOf(plagiarismCaseId));
    }

    default PlagiarismCaseDetailDTO findDetailDtoByIdElseThrow(long plagiarismCaseId) {
        return getArbitraryValueElseThrow(findDetailDtoById(plagiarismCaseId), String.valueOf(plagiarismCaseId));
    }

    /**
     * Count the number of plagiarism cases for a given exercise id excluding deleted users.
     *
     * @param exerciseId the id of the exercise
     * @return the number of plagiarism cases
     */
    @Query("""
            SELECT COUNT(plagiarismCase)
            FROM PlagiarismCase plagiarismCase
            WHERE plagiarismCase.student.deleted = FALSE
                AND plagiarismCase.exercise.id = :exerciseId
            """)
    long countByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Sets the verdict of a plagiarism case, but only if the case has no verdict yet, the student was notified with a post and the case still contains a
     * confirmed comparison as evidence: a new plagiarism check can remove the comparisons of a case without a verdict, an editor can reset the status of a
     * comparison, and a verdict cannot be reverted.
     * All conditions are part of the update itself, so two concurrent verdicts cannot both succeed, and a case whose post was already deleted gets no verdict.
     * The bulk update bypasses the auditing listener, so the last modification is set explicitly, to the date of the verdict and the login of the instructor.
     *
     * @param plagiarismCaseId      the id of the plagiarism case
     * @param verdict               the verdict
     * @param verdictMessage        the message of a warning, otherwise null
     * @param verdictPointDeduction the point deduction in percent of a point deduction verdict, otherwise 0
     * @param verdictDate           the date of the verdict
     * @param verdictBy             the instructor who determined the verdict
     * @return 1 if the verdict was set, 0 if the case already has a verdict, no post or no confirmed comparison
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE PlagiarismCase plagiarismCase
            SET plagiarismCase.verdict = :verdict,
                plagiarismCase.verdictMessage = :verdictMessage,
                plagiarismCase.verdictPointDeduction = :verdictPointDeduction,
                plagiarismCase.verdictDate = :verdictDate,
                plagiarismCase.verdictBy = :verdictBy,
                plagiarismCase.lastModifiedDate = :#{#verdictDate.toInstant()},
                plagiarismCase.lastModifiedBy = :#{#verdictBy.login}
            WHERE plagiarismCase.id = :plagiarismCaseId
                AND plagiarismCase.verdict IS NULL
                AND EXISTS (
                    SELECT post.id
                    FROM Post post
                    WHERE post.plagiarismCase.id = plagiarismCase.id
                )
                AND EXISTS (
                    SELECT plagiarismSubmission.id
                    FROM PlagiarismSubmission plagiarismSubmission
                    WHERE plagiarismSubmission.plagiarismCase.id = plagiarismCase.id
                        AND plagiarismSubmission.plagiarismComparison.status = de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.CONFIRMED
                )
            """)
    int setVerdictIfAbsent(@Param("plagiarismCaseId") long plagiarismCaseId, @Param("verdict") PlagiarismVerdict verdict, @Param("verdictMessage") String verdictMessage,
            @Param("verdictPointDeduction") int verdictPointDeduction, @Param("verdictDate") ZonedDateTime verdictDate, @Param("verdictBy") User verdictBy);

    /**
     * Takes a write lock on a plagiarism case, so that deciding to delete it and setting its verdict happen one after the
     * other. The lock is held until the surrounding transaction ends, see {@link #deleteIfWithoutSubmissionsAndVerdict}.
     * Only the case row is locked, without joins, so that every database locks exactly this row.
     *
     * @param plagiarismCaseId the id of the plagiarism case
     * @return the locked plagiarism case, if it still exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
            WHERE plagiarismCase.id = :plagiarismCaseId
            """)
    Optional<PlagiarismCase> findByIdForUpdate(@Param("plagiarismCaseId") long plagiarismCaseId);

    @Query("""
            SELECT COUNT(plagiarismSubmission)
            FROM PlagiarismSubmission plagiarismSubmission
            WHERE plagiarismSubmission.plagiarismCase.id = :plagiarismCaseId
            """)
    long countPlagiarismSubmissionsByPlagiarismCaseId(@Param("plagiarismCaseId") long plagiarismCaseId);

    /**
     * Deletes a plagiarism case, together with its notification and the answers to it, if it no longer has any plagiarism
     * submission and no verdict was determined for it.
     * <p>
     * The case is locked before it is checked, so a verdict that is set at the same time either lands first and keeps the
     * case, or waits for the deletion and then finds no case to set it on. Without the lock, a verdict set between the
     * check and the deletion would be deleted with the case. The lock does not hold back a submission that is added to the case
     * at the same time; the database then refuses the deletion, because a case with submissions cannot be deleted.
     *
     * @param plagiarismCaseId the id of the plagiarism case
     * @return whether the case was deleted
     */
    @Transactional // ok because the lock must be held from the check until the deletion
    default boolean deleteIfWithoutSubmissionsAndVerdict(long plagiarismCaseId) {
        var plagiarismCase = findByIdForUpdate(plagiarismCaseId);
        if (plagiarismCase.isEmpty() || plagiarismCase.get().getVerdict() != null || countPlagiarismSubmissionsByPlagiarismCaseId(plagiarismCaseId) > 0) {
            return false;
        }
        delete(plagiarismCase.get());
        return true;
    }

    @Query("""
            SELECT DISTINCT plagiarismSubmission.plagiarismCase.id
            FROM PlagiarismSubmission plagiarismSubmission
            WHERE plagiarismSubmission.id IN :plagiarismSubmissionIds
                AND plagiarismSubmission.plagiarismCase IS NOT NULL
            """)
    List<Long> findIdsByPlagiarismSubmissionIds(@Param("plagiarismSubmissionIds") Collection<Long> plagiarismSubmissionIds);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE PlagiarismSubmission plagiarismSubmission
            SET plagiarismSubmission.plagiarismCase = NULL
            WHERE plagiarismSubmission.id IN :plagiarismSubmissionIds
            """)
    void removePlagiarismSubmissionsFromCases(@Param("plagiarismSubmissionIds") Collection<Long> plagiarismSubmissionIds);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE PlagiarismComparison plagiarismComparison
            SET plagiarismComparison.status = :status
            WHERE plagiarismComparison.id = :plagiarismComparisonId
            """)
    void updatePlagiarismComparisonStatus(@Param("plagiarismComparisonId") long plagiarismComparisonId, @Param("status") PlagiarismStatus status);

    /**
     * Denies a plagiarism comparison: removes its plagiarism submissions from their plagiarism cases, deletes each of these cases that has no
     * plagiarism submission left and sets the status of the comparison to denied. If one of the cases has a verdict, nothing changes, because
     * the submissions are the evidence for the verdict.
     * <p>
     * The cases are locked in the order of their ids before they are checked, so a verdict that is set at the same time either lands
     * first and keeps the submissions, or waits until the comparison was denied and the empty cases deleted.
     * <p>
     * The transaction reads committed data, so that the count of the remaining submissions of a case sees a denial that finished while this
     * one waited for a lock. With repeatable reads, the default of MySQL, the count would read the snapshot taken at the first read without
     * a lock, for example when a locked case loads its associations, and could keep a case without submissions. Call it outside of a
     * transaction: a surrounding transaction keeps its own isolation.
     *
     * @param plagiarismComparisonId  the id of the plagiarism comparison
     * @param plagiarismSubmissionIds the ids of the plagiarism submissions of the comparison
     * @return false if one of the cases has a verdict, true if the comparison was denied
     */
    @Transactional(isolation = Isolation.READ_COMMITTED) // ok because the locks must be held from the check until the comparison is denied
    default boolean denyPlagiarismComparisonIfCasesHaveNoVerdict(long plagiarismComparisonId, Collection<Long> plagiarismSubmissionIds) {
        var sortedPlagiarismCaseIds = lockCasesIfWithoutVerdict(plagiarismSubmissionIds);
        if (sortedPlagiarismCaseIds.isEmpty()) {
            return false;
        }
        removePlagiarismSubmissionsFromCases(plagiarismSubmissionIds);
        sortedPlagiarismCaseIds.get().forEach(this::deleteIfWithoutSubmissionsAndVerdict);
        updatePlagiarismComparisonStatus(plagiarismComparisonId, PlagiarismStatus.DENIED);
        return true;
    }

    /**
     * Resets the status of a plagiarism comparison to none, unless one of the cases of its plagiarism submissions has a verdict: the comparison is the
     * evidence for the verdict, and a student may only read the submission of the other student through a confirmed comparison. The cases are locked
     * like in {@link #denyPlagiarismComparisonIfCasesHaveNoVerdict}, for the same reasons. Call it outside of a transaction.
     *
     * @param plagiarismComparisonId  the id of the plagiarism comparison
     * @param plagiarismSubmissionIds the ids of the plagiarism submissions of the comparison
     * @return false if one of the cases has a verdict, true if the status was reset
     */
    @Transactional(isolation = Isolation.READ_COMMITTED) // ok because the locks must be held from the check until the status is reset
    default boolean resetPlagiarismComparisonStatusIfCasesHaveNoVerdict(long plagiarismComparisonId, Collection<Long> plagiarismSubmissionIds) {
        if (lockCasesIfWithoutVerdict(plagiarismSubmissionIds).isEmpty()) {
            return false;
        }
        updatePlagiarismComparisonStatus(plagiarismComparisonId, PlagiarismStatus.NONE);
        return true;
    }

    /**
     * Locks the plagiarism cases of the given plagiarism submissions in the order of their ids and checks that none of them has a verdict.
     *
     * @param plagiarismSubmissionIds the ids of the plagiarism submissions
     * @return the sorted ids of the locked cases, empty if one of them has a verdict
     */
    private Optional<List<Long>> lockCasesIfWithoutVerdict(Collection<Long> plagiarismSubmissionIds) {
        List<Long> sortedPlagiarismCaseIds = findIdsByPlagiarismSubmissionIds(plagiarismSubmissionIds).stream().sorted().toList();
        for (long plagiarismCaseId : sortedPlagiarismCaseIds) {
            var plagiarismCase = findByIdForUpdate(plagiarismCaseId);
            if (plagiarismCase.isPresent() && plagiarismCase.get().getVerdict() != null) {
                return Optional.empty();
            }
        }
        return Optional.of(sortedPlagiarismCaseIds);
    }

    /**
     * Sets the verdict of a plagiarism case like {@link #setVerdictIfAbsent}, after taking a write lock on the case.
     * <p>
     * Deleting the notification post of a case takes the same lock, see {@link #deletePostIfNoVerdict}. Because the update only
     * starts once the lock is held, it sees a deletion that committed in the meantime and then sets no verdict. Without the lock,
     * the update could still see a post that is being deleted, and the case would end up with a verdict but no notification.
     *
     * @param plagiarismCaseId      the id of the plagiarism case
     * @param verdict               the verdict
     * @param verdictMessage        the message of a warning, otherwise null
     * @param verdictPointDeduction the point deduction in percent of a point deduction verdict, otherwise 0
     * @param verdictDate           the date of the verdict
     * @param verdictBy             the instructor who determined the verdict
     * @return 1 if the verdict was set, 0 if the case does not exist, already has a verdict or has no post
     */
    @Transactional // ok because the lock must be held from the check until the update
    default int setVerdictIfAbsentLocked(long plagiarismCaseId, PlagiarismVerdict verdict, String verdictMessage, int verdictPointDeduction, ZonedDateTime verdictDate,
            User verdictBy) {
        if (findByIdForUpdate(plagiarismCaseId).isEmpty()) {
            return 0;
        }
        return setVerdictIfAbsent(plagiarismCaseId, verdict, verdictMessage, verdictPointDeduction, verdictDate, verdictBy);
    }

    /**
     * The outcome of {@link #deletePostIfNoVerdict}.
     */
    enum PostDeletionResult {
        /** The post was deleted. */
        DELETED,
        /** The case has a verdict, so its notification is kept. */
        VERDICT_DETERMINED,
        /** The case does not exist or its post is not the given one, for example because it was already deleted. */
        POST_NOT_FOUND
    }

    /**
     * Deletes the notification post of a plagiarism case, together with its answers and reactions, unless the case has a verdict.
     * <p>
     * The case is locked before it is checked, so a verdict that is set at the same time either lands first and keeps the post,
     * or waits and then finds no post. Only the given post is deleted: if it was already deleted and the case got a new post in
     * the meantime, the new post is kept.
     *
     * @param plagiarismCaseId the id of the plagiarism case
     * @param postId           the id of the post to delete
     * @return whether the post was deleted, or why not
     */
    @Transactional // ok because the lock must be held from the check until the deletion
    default PostDeletionResult deletePostIfNoVerdict(long plagiarismCaseId, long postId) {
        var plagiarismCase = findByIdForUpdate(plagiarismCaseId);
        if (plagiarismCase.isEmpty() || plagiarismCase.get().getPost() == null || !plagiarismCase.get().getPost().getId().equals(postId)) {
            return PostDeletionResult.POST_NOT_FOUND;
        }
        if (plagiarismCase.get().getVerdict() != null) {
            return PostDeletionResult.VERDICT_DETERMINED;
        }
        // the case removes its orphaned post when the transaction commits, and the post removes its answers and reactions
        plagiarismCase.get().setPost(null);
        return PostDeletionResult.DELETED;
    }
}
