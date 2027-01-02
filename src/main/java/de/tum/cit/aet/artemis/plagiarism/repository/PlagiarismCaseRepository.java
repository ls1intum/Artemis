package de.tum.cit.aet.artemis.plagiarism.repository;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.repository.PostTutorSuggestionRepository;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseDetailDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseInfoDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseOverviewDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismSubmissionForCaseDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.StudentPlagiarismCaseDTO;

/**
 * Spring Data JPA repository for the PlagiarismCase entity.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@Repository
public interface PlagiarismCaseRepository extends ArtemisJpaRepository<PlagiarismCase, Long>, PostTutorSuggestionRepository {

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
            SELECT pc.id, pc.verdict, pc.createdByContinuousPlagiarismControl
            FROM PlagiarismCase pc
                JOIN pc.post post
            WHERE pc.exercise.id = :exerciseId AND pc.student.id = :userId
            """)
    Optional<PlagiarismCaseInfoDTO> findNotifiedCaseInfo(long userId, long exerciseId);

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
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO(
                COALESCE(pc.student.id, teamStudent.id), pc.exercise.id, pc.verdict, pc.verdictPointDeduction)
            FROM PlagiarismCase pc
                LEFT JOIN pc.team.students teamStudent
            WHERE pc.exercise.exerciseGroup.exam.id = :examId
                AND (pc.student IS NOT NULL OR teamStudent.id IS NOT NULL)
                AND (:allStudents = TRUE OR COALESCE(pc.student.id, teamStudent.id) IN :studentIds)
            """)
    List<PlagiarismCaseScoreDTO> findExamScoreInformation(long examId, boolean allStudents, Set<Long> studentIds);

    /**
     * Projects the plagiarism fields that affect the course scores of all students in a course, like {@link #findScoreInformationByStudentIdAndExerciseIds} for one student.
     * Team cases are resolved to one entry per team member; a team case without members has no affected student and is left out.
     *
     * @param courseId    the course whose exercises are looked at
     * @param allStudents whether to include every student in the course
     * @param studentIds  students to include when allStudents is false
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
                AND (:allStudents = TRUE OR COALESCE(plagiarismCase.student.id, teamStudent.id) IN :studentIds)
                AND (plagiarismCase.student IS NOT NULL OR teamStudent.id IS NOT NULL)
            """)
    List<PlagiarismCaseScoreDTO> findCourseScoreInformation(long courseId, boolean allStudents, Set<Long> studentIds);

    default List<PlagiarismCaseScoreDTO> findScoreInformationByCourseId(long courseId) {
        return findCourseScoreInformation(courseId, true, Set.of());
    }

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
     * Deletes a case that has neither submissions nor a verdict. The database also deletes its notification with the answers and reactions.
     *
     * @param plagiarismCaseId the id of the case
     * @return the number of deleted cases, zero if the case has a submission or a verdict
     */
    @Transactional // ok because the messages and their post must be deleted together
    default int deleteIfWithoutSubmissionsAndVerdict(long plagiarismCaseId) {
        int messages = deleteTutorSuggestionMessages(findTutorSessionIdsIfUnresolved(plagiarismCaseId));
        int deleted = deleteCaseIfUnresolved(plagiarismCaseId);
        if (messages > 0 && deleted == 0) {
            // The case became ineligible between the two statements. Roll back the message deletion as well.
            throw new IllegalStateException("Plagiarism case " + plagiarismCaseId + " changed during deletion");
        }
        return deleted;
    }

    String WITHOUT_SUBMISSIONS_AND_VERDICT = """
            WHERE plagiarismCase.id = :plagiarismCaseId
                AND plagiarismCase.verdict IS NULL
                AND NOT EXISTS (SELECT submission.id FROM PlagiarismSubmission submission WHERE submission.plagiarismCase.id = :plagiarismCaseId)
            """;

    @Query("""
            SELECT s.id
            FROM IrisTutorSuggestionSession s
                JOIN Post p ON p.id = s.postId
                JOIN p.plagiarismCase plagiarismCase
            """ + WITHOUT_SUBMISSIONS_AND_VERDICT + """
            ORDER BY s.id
            """)
    List<Long> findTutorSessionIdsIfUnresolved(@Param("plagiarismCaseId") long plagiarismCaseId);

    @Modifying
    @Query("""
            DELETE FROM PlagiarismCase plagiarismCase
            """ + WITHOUT_SUBMISSIONS_AND_VERDICT)
    int deleteCaseIfUnresolved(@Param("plagiarismCaseId") long plagiarismCaseId);

    /**
     * Deletes a case. The database also deletes its notification with the answers and reactions. The submissions have to be detached before.
     *
     * @param plagiarismCaseId the id of the case
     */
    @Transactional // ok because the messages and their post must be deleted together
    default void deleteCase(long plagiarismCaseId) {
        deleteTutorSuggestionMessages(findTutorSessionIdsByCaseIds(List.of(plagiarismCaseId)));
        deleteCaseById(plagiarismCaseId);
    }

    @Modifying
    @Query("""
            DELETE FROM PlagiarismCase plagiarismCase
            WHERE plagiarismCase.id = :plagiarismCaseId
            """)
    void deleteCaseById(@Param("plagiarismCaseId") long plagiarismCaseId);

    @Query("""
            SELECT DISTINCT submission.plagiarismCase.id
            FROM PlagiarismSubmission submission
            WHERE submission.plagiarismComparison.id = :comparisonId
                AND submission.plagiarismCase IS NOT NULL
            """)
    List<Long> findCaseIdsByComparisonId(@Param("comparisonId") long comparisonId);

    @Modifying
    @Query("""
            UPDATE PlagiarismSubmission submission
            SET submission.plagiarismCase = NULL
            WHERE submission.plagiarismComparison.id = :comparisonId
            """)
    void detachSubmissionsOfComparison(@Param("comparisonId") long comparisonId);

    /**
     * A comparison that supports a recorded verdict must remain confirmed for both students.
     *
     * @param comparisonId the id of the comparison
     * @param status       the requested status
     * @return the number of updated comparisons
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE PlagiarismComparison comparison
            SET comparison.status = :status
            WHERE comparison.id = :comparisonId
                AND NOT EXISTS (
                    SELECT submission.id
                    FROM PlagiarismSubmission submission
                    WHERE submission.plagiarismComparison.id = :comparisonId
                        AND submission.plagiarismCase.verdict IS NOT NULL
                )
            """)
    int updateComparisonStatusIfNoVerdict(@Param("comparisonId") long comparisonId, @Param("status") PlagiarismStatus status);

    /**
     * Denies the comparison and removes its submissions from both cases only if the status update succeeded.
     *
     * @param comparisonId the id of the comparison
     * @return whether the comparison was denied
     */
    @Transactional // ok because the status change and removal of the submissions must commit together
    default boolean denyPlagiarismComparisonIfCasesHaveNoVerdict(long comparisonId) {
        if (updateComparisonStatusIfNoVerdict(comparisonId, PlagiarismStatus.DENIED) == 0) {
            return false;
        }
        var caseIds = findCaseIdsByComparisonId(comparisonId);
        detachSubmissionsOfComparison(comparisonId);
        caseIds.forEach(this::deleteIfWithoutSubmissionsAndVerdict);
        return true;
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
     * Match the post id so a repeated deletion cannot remove a new notification.
     *
     * @param plagiarismCaseId the id of the plagiarism case
     * @param postId           the id of the post to delete
     * @return whether the post was deleted, or why not
     */
    @Transactional // ok because orphan removal requires a managed case
    default PostDeletionResult deletePostIfNoVerdict(long plagiarismCaseId, long postId) {
        var plagiarismCase = findById(plagiarismCaseId);
        if (plagiarismCase.isEmpty() || plagiarismCase.get().getPost() == null || !plagiarismCase.get().getPost().getId().equals(postId)) {
            return PostDeletionResult.POST_NOT_FOUND;
        }
        if (plagiarismCase.get().getVerdict() != null) {
            return PostDeletionResult.VERDICT_DETERMINED;
        }
        deleteTutorSuggestionMessages(findTutorSessionIdsByPostId(postId));
        // the case removes its orphaned post when the transaction commits, and the post removes its answers and reactions
        plagiarismCase.get().setPost(null);
        return PostDeletionResult.DELETED;
    }

    /**
     * Whether a plagiarism case of the student or of a team of the student in the course has the given verdict.
     *
     * @param courseId  the course
     * @param studentId the student
     * @param verdict   the verdict to look for
     * @return true if there is such a case
     */
    @Query("""
            SELECT COUNT(plagiarismCase) > 0
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.team team
                LEFT JOIN team.students teamStudent
            WHERE plagiarismCase.exercise.course.id = :courseId
                AND plagiarismCase.verdict = :verdict
                AND (plagiarismCase.student.id = :studentId OR teamStudent.id = :studentId)
            """)
    boolean existsByCourseIdAndStudentIdAndVerdict(@Param("courseId") long courseId, @Param("studentId") long studentId, @Param("verdict") PlagiarismVerdict verdict);

    @Query("""
            SELECT plagiarismCase.id, exercise.id, COALESCE(course.id, exam.course.id), plagiarismCase.verdict, plagiarismCase.createdByContinuousPlagiarismControl
            FROM PlagiarismCase plagiarismCase
                JOIN plagiarismCase.post post
                JOIN plagiarismCase.exercise exercise
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
            WHERE exercise.id IN :exerciseIds
                AND plagiarismCase.student.id = :userId
            """)
    List<StudentPlagiarismCaseDTO> findCommunicatedCasesOfStudent(@Param("userId") long userId, @Param("exerciseIds") Set<Long> exerciseIds);
}
