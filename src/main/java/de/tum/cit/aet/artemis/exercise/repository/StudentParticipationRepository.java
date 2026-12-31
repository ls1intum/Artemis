package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static java.util.stream.Collectors.toMap;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackAffectedStudentDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDetailDTO;
import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamSubmissionGateDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.ParticipationFilter;
import de.tum.cit.aet.artemis.exercise.domain.participation.IdToPresentationScoreSum;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.AssessmentCandidateDTO;
import de.tum.cit.aet.artemis.exercise.dto.AssessmentPublicationRecipientDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.DashboardParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.DetailedResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExamGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExamParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExamSubmissionScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseAttemptIdDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationOverviewRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.PracticeExamAttemptDTO;
import de.tum.cit.aet.artemis.exercise.dto.PracticeExamSubmissionDTO;
import de.tum.cit.aet.artemis.exercise.dto.StartedExerciseDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamParticipationNameRowDTO;

/**
 * Spring Data JPA repository for the Participation entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface StudentParticipationRepository extends ArtemisJpaRepository<StudentParticipation, Long>, JpaSpecificationExecutor<StudentParticipation> {

    /**
     * Converts List<[participationId, submissionCount]> into Map<participationId -> submissionCount>
     *
     * @param participationIdAndSubmissionCountPairs list of pairs (participationId, submissionCount)
     * @return map of participation id to submission count
     */
    private static Map<Long, Integer> convertListOfCountsIntoMap(List<long[]> participationIdAndSubmissionCountPairs) {
        // @formatter:off
        return participationIdAndSubmissionCountPairs.stream().collect(Collectors
            .toMap(
        participationIdAndSubmissionCountPair -> participationIdAndSubmissionCountPair[0], // participationId
        participationIdAndSubmissionCountPair -> Math.toIntExact(participationIdAndSubmissionCountPair[1]) // submissionCount
            )
        );
        // @formatter:on
    }

    Set<StudentParticipation> findByExerciseId(long exerciseId);

    @Query("""
            SELECT s.login, s.firstName, s.lastName
            FROM StudentParticipation p
                JOIN p.student s
            WHERE p.exercise.id = :exerciseId
            """)
    List<UserNameAndLoginDTO> findStudentNamesByExerciseId(long exerciseId);

    @Query("""
            SELECT p.id, t.name, t.shortName, s.firstName, s.lastName, s.login
            FROM StudentParticipation p
                JOIN p.team t
                LEFT JOIN t.students s
            WHERE p.exercise.id = :exerciseId
            """)
    List<TeamParticipationNameRowDTO> findTeamNamesByExerciseId(long exerciseId);

    // NOTE: we have an edge case for quizzes where we need to take the first submission and not the last one
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO(
                participation.id,
                student.id,
                exercise.id,
                result.score,
                result.rated,
                participation.presentationScore,
                de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ)
            FROM StudentParticipation participation
                JOIN participation.student student
                JOIN participation.exercise exercise
                JOIN participation.submissions submission
                JOIN submission.results result
            WHERE exercise.course.id IN :courseIds
                AND student.id = :studentId
                AND TYPE(exercise) = QuizExercise
                AND participation.testRun = FALSE
                AND result.rated = TRUE
                AND result.completionDate IS NOT NULL
                AND result.score IS NOT NULL
                AND submission.submissionDate IS NOT NULL
                AND submission.submissionDate = (
                    SELECT MIN(innerSubmission.submissionDate)
                    FROM Submission innerSubmission
                    WHERE innerSubmission.participation = participation
                 )
                AND result.completionDate = (
                    SELECT MAX(innerResult.completionDate)
                    FROM Result innerResult
                    WHERE innerResult.submission = submission
                 )
            """)
    Set<CourseGradeScoreDTO> findIndividualQuizGradesByCourseIdAndStudentId(@Param("courseIds") Collection<Long> courseIds, @Param("studentId") long studentId);

    // NOTE: we add a minimal grace period of 1 second because processing a commit can take a bit of time
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO(p.id, u.id, ex.id, r.score, r.rated, p.presentationScore,
                CASE TYPE(ex)
                    WHEN ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    ELSE de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END)
            FROM StudentParticipation p
                JOIN p.student u
                JOIN p.exercise ex
                JOIN p.submissions s
                JOIN s.results r
            WHERE ex.course.id IN :courseIds
                AND TYPE(ex) <> QuizExercise
                AND p.testRun = FALSE
                AND u.id = :studentId
                AND (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r.submission.participation.exercise) <> ProgrammingExercise AND r.successful = TRUE))
                AND r.rated = TRUE
                AND r.completionDate IS NOT NULL
                AND r.score IS NOT NULL
                AND s.submissionDate IS NOT NULL
                AND s.submissionDate = (
                    SELECT MAX(s2.submissionDate) FROM Submission s2
                    WHERE s2.participation = p
                        AND (ex.dueDate IS NULL OR s2.submissionDate <= FUNCTION('timestampadd', SECOND,
                            de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_GRACE_PERIOD_SECONDS, COALESCE(p.individualDueDate, ex.dueDate)))
                )
                AND r.completionDate = (SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                    AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r2.submission.participation.exercise) <> ProgrammingExercise AND r2.successful = TRUE)))
            """)
    Set<CourseGradeScoreDTO> findIndividualGradesByCourseIdAndStudentId(@Param("courseIds") Collection<Long> courseIds, @Param("studentId") long studentId);

    // Quizzes do not support team exercises, so we can safely ignore them here
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO(p.id, u.id, ex.id, r.score, r.rated, p.presentationScore,
                CASE TYPE(ex)
                    WHEN ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    ELSE de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END)
            FROM StudentParticipation p
                JOIN p.team t
                JOIN t.students u
                JOIN p.exercise ex
                JOIN p.submissions s
                JOIN s.results r
            WHERE ex.course.id IN :courseIds
                AND p.testRun = FALSE
                AND u.id = :studentId
                AND (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r.submission.participation.exercise) <> ProgrammingExercise AND r.successful = TRUE))
                AND r.rated = TRUE
                AND r.completionDate IS NOT NULL
                AND r.score IS NOT NULL
                AND s.submissionDate IS NOT NULL
                AND s.submissionDate = (
                    SELECT MAX(s2.submissionDate) FROM Submission s2
                    WHERE s2.participation = p
                        AND (ex.dueDate IS NULL OR s2.submissionDate <= FUNCTION('timestampadd', SECOND,
                            de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_GRACE_PERIOD_SECONDS, COALESCE(p.individualDueDate, ex.dueDate)))
                )
                AND r.completionDate = (SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                    AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r2.submission.participation.exercise) <> ProgrammingExercise AND r2.successful = TRUE)))
            """)
    Set<CourseGradeScoreDTO> findTeamGradesByCourseIdAndStudentId(@Param("courseIds") Collection<Long> courseIds, @Param("studentId") long studentId);

    /**
     * Projects the latest rated result for each visible individual non-quiz participation in the course overview.
     * Unlike the shared course-score query, a newer submission without a result does not suppress the preceding grade.
     *
     * @param exerciseIds     the visible non-quiz exercise ids
     * @param studentId       the requesting student
     * @param calculationTime the request timestamp used to apply manual assessment publication
     * @return one latest relevant grade per participation
     */
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO(p.id, u.id, ex.id, r.score, r.rated, p.presentationScore,
                CASE TYPE(ex)
                    WHEN ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    ELSE de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END)
            FROM StudentParticipation p
                JOIN p.student u
                JOIN p.exercise ex
                JOIN p.submissions s
                JOIN s.results r
            WHERE ex.id IN :exerciseIds
                AND TYPE(ex) <> QuizExercise
                AND p.testRun = FALSE
                AND u.id = :studentId
                AND (ex.dueDate IS NULL OR s.submissionDate <= FUNCTION('timestampadd', SECOND, de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_GRACE_PERIOD_SECONDS, COALESCE(p.individualDueDate, ex.dueDate)))
                AND (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r.submission.participation.exercise) <> ProgrammingExercise AND r.successful = TRUE))
                AND r.rated = TRUE
                AND (r.assessmentType IS NULL
                    OR r.assessmentType NOT IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL, de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
                    OR ex.assessmentDueDate IS NULL OR ex.assessmentDueDate < :calculationTime)
                AND r.completionDate IS NOT NULL
                AND r.score IS NOT NULL
                AND s.submissionDate IS NOT NULL
                AND NOT EXISTS (
                    SELECT newerResult
                    FROM Result newerResult
                    WHERE newerResult.submission.participation = p
                        AND (newerResult.assessmentType IS NULL OR newerResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(newerResult.submission.participation.exercise) <> ProgrammingExercise AND newerResult.successful = TRUE))
                        AND newerResult.rated = TRUE
                        AND (newerResult.assessmentType IS NULL
                            OR newerResult.assessmentType NOT IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL, de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
                            OR ex.assessmentDueDate IS NULL OR ex.assessmentDueDate < :calculationTime)
                        AND newerResult.completionDate IS NOT NULL
                        AND newerResult.score IS NOT NULL
                        AND newerResult.submission.submissionDate IS NOT NULL
                        AND (ex.dueDate IS NULL OR newerResult.submission.submissionDate <= FUNCTION('timestampadd', SECOND, de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_GRACE_PERIOD_SECONDS, COALESCE(p.individualDueDate, ex.dueDate)))
                        AND (newerResult.completionDate > r.completionDate
                            OR (newerResult.completionDate = r.completionDate AND newerResult.id > r.id))
                )
            """)
    Set<CourseGradeScoreDTO> findIndividualGradesForCourseOverview(@Param("exerciseIds") Collection<Long> exerciseIds, @Param("studentId") long studentId,
            @Param("calculationTime") ZonedDateTime calculationTime);

    /**
     * Projects the latest rated result for each visible team participation in the course overview, independently of
     * any newer resultless submission.
     *
     * @param exerciseIds     the visible team exercise ids
     * @param studentId       the requesting student
     * @param calculationTime the request timestamp used to apply manual assessment publication
     * @return one latest relevant grade per participation
     */
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO(p.id, u.id, ex.id, r.score, r.rated, p.presentationScore,
                CASE TYPE(ex)
                    WHEN ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    ELSE de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END)
            FROM StudentParticipation p
                JOIN p.team t
                JOIN t.students u
                JOIN p.exercise ex
                JOIN p.submissions s
                JOIN s.results r
            WHERE ex.id IN :exerciseIds
                AND p.testRun = FALSE
                AND u.id = :studentId
                AND (ex.dueDate IS NULL OR s.submissionDate <= FUNCTION('timestampadd', SECOND, de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_GRACE_PERIOD_SECONDS, COALESCE(p.individualDueDate, ex.dueDate)))
                AND (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r.submission.participation.exercise) <> ProgrammingExercise AND r.successful = TRUE))
                AND r.rated = TRUE
                AND (r.assessmentType IS NULL
                    OR r.assessmentType NOT IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL, de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
                    OR ex.assessmentDueDate IS NULL OR ex.assessmentDueDate < :calculationTime)
                AND r.completionDate IS NOT NULL
                AND r.score IS NOT NULL
                AND s.submissionDate IS NOT NULL
                AND NOT EXISTS (
                    SELECT newerResult
                    FROM Result newerResult
                    WHERE newerResult.submission.participation = p
                        AND (newerResult.assessmentType IS NULL OR newerResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(newerResult.submission.participation.exercise) <> ProgrammingExercise AND newerResult.successful = TRUE))
                        AND newerResult.rated = TRUE
                        AND (newerResult.assessmentType IS NULL
                            OR newerResult.assessmentType NOT IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL, de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
                            OR ex.assessmentDueDate IS NULL OR ex.assessmentDueDate < :calculationTime)
                        AND newerResult.completionDate IS NOT NULL
                        AND newerResult.score IS NOT NULL
                        AND newerResult.submission.submissionDate IS NOT NULL
                        AND (ex.dueDate IS NULL OR newerResult.submission.submissionDate <= FUNCTION('timestampadd', SECOND, de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_GRACE_PERIOD_SECONDS, COALESCE(p.individualDueDate, ex.dueDate)))
                        AND (newerResult.completionDate > r.completionDate
                            OR (newerResult.completionDate = r.completionDate AND newerResult.id > r.id))
                )
            """)
    Set<CourseGradeScoreDTO> findTeamGradesForCourseOverview(@Param("exerciseIds") Collection<Long> exerciseIds, @Param("studentId") long studentId,
            @Param("calculationTime") ZonedDateTime calculationTime);

    // NOTE: we have an edge case for quizzes where we need to take the first submission and not the last one
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO(p.id, u.id, ex.id, r.score, r.rated, p.presentationScore, de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ)
            FROM StudentParticipation p
                JOIN p.student u
                JOIN p.exercise ex
                JOIN p.submissions s
                JOIN s.results r
            WHERE ex.course.id = :courseId
                AND (:allStudents = TRUE OR u.id IN :studentIds)
                AND TYPE(ex) = QuizExercise
                AND p.testRun = FALSE
                AND r.rated = TRUE
                AND r.completionDate IS NOT NULL
                AND r.score IS NOT NULL
                AND s.submissionDate IS NOT NULL
                AND s.submissionDate = (SELECT MIN(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p)
                AND r.completionDate = (SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s)
            """)
    Set<CourseGradeScoreDTO> findIndividualQuizGradesByCourseId(long courseId, boolean allStudents, Collection<Long> studentIds);

    default Set<CourseGradeScoreDTO> findIndividualQuizGradesByCourseId(long courseId) {
        return findIndividualQuizGradesByCourseId(courseId, true, Set.of());
    }

    /**
     * Rank only on-time submissions, including the processing grace period. A later practice submission must
     * not hide a grade. Keep on-time submissions without eligible results in the window, so an ungraded
     * submission or an unrated regrade cannot restore an older grade. Keep distinct grades at equal timestamps.
     *
     * @param courseId    course to restrict the windows to
     * @param allStudents whether to include every student in the course
     * @param studentIds  students to include when allStudents is false
     * @return latest grades for individual non-quiz exercises
     */
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO(
                g.participationId, g.studentId, g.exerciseId, g.score, g.rated, g.presentationScore,
                CASE TYPE(ex)
                    WHEN ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    ELSE de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END)
            FROM (
                SELECT p.id AS participationId, p.student.id AS studentId, ex.id AS exerciseId,
                    r.score AS score, r.rated AS rated, p.presentationScore AS presentationScore,
                    s.submissionDate AS submittedAt, MAX(s.submissionDate) OVER (PARTITION BY p.id) AS latestSubmission,
                    r.completionDate AS completedAt, MAX(r.completionDate) OVER (PARTITION BY s.id) AS latestCompletion
                FROM StudentParticipation p
                    JOIN p.exercise ex
                    JOIN p.submissions s
                    LEFT JOIN s.results r ON r.assessmentType IS NULL
                        OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                        OR (TYPE(ex) <> ProgrammingExercise AND r.successful = TRUE)
                WHERE ex.course.id = :courseId
                    AND (:allStudents = TRUE OR p.student.id IN :studentIds)
                    AND TYPE(ex) <> QuizExercise
                    AND p.testRun = FALSE
                    AND p.student IS NOT NULL
                    AND (ex.dueDate IS NULL OR s.submissionDate <= FUNCTION('timestampadd', SECOND,
                        de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_GRACE_PERIOD_SECONDS, COALESCE(p.individualDueDate, ex.dueDate)))
            ) g
                JOIN Exercise ex ON ex.id = g.exerciseId
            WHERE g.submittedAt = g.latestSubmission
                AND g.completedAt = g.latestCompletion
                AND g.rated = TRUE
                AND g.score IS NOT NULL
            """)
    Set<CourseGradeScoreDTO> findIndividualGradesByCourseId(long courseId, boolean allStudents, Collection<Long> studentIds);

    default Set<CourseGradeScoreDTO> findIndividualGradesByCourseId(long courseId) {
        return findIndividualGradesByCourseId(courseId, true, Set.of());
    }

    // Quizzes do not support team exercises, so we can safely ignore them here
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO(p.id, u.id, ex.id, r.score, r.rated, p.presentationScore,
                CASE TYPE(ex)
                    WHEN ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    ELSE de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END)
            FROM StudentParticipation p
                JOIN p.team t
                JOIN t.students u
                JOIN p.exercise ex
                JOIN p.submissions s
                JOIN s.results r
            WHERE ex.course.id = :courseId
                AND (:allStudents = TRUE OR u.id IN :studentIds)
                AND p.testRun = FALSE
                AND p.team IS NOT NULL
                AND (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r.submission.participation.exercise) <> ProgrammingExercise AND r.successful = TRUE))
                AND r.rated = TRUE
                AND r.completionDate IS NOT NULL
                AND r.score IS NOT NULL
                AND s.submissionDate IS NOT NULL
                AND s.submissionDate = (
                    SELECT MAX(s2.submissionDate) FROM Submission s2
                    WHERE s2.participation = p
                        AND (ex.dueDate IS NULL OR s2.submissionDate <= FUNCTION('timestampadd', SECOND,
                            de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_GRACE_PERIOD_SECONDS, COALESCE(p.individualDueDate, ex.dueDate)))
                )
                AND r.completionDate = (SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                    AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r2.submission.participation.exercise) <> ProgrammingExercise AND r2.successful = TRUE)))
            """)
    Set<CourseGradeScoreDTO> findTeamGradesByCourseId(long courseId, boolean allStudents, Collection<Long> studentIds);

    default Set<CourseGradeScoreDTO> findTeamGradesByCourseId(long courseId) {
        return findTeamGradesByCourseId(courseId, true, Set.of());
    }

    @Query("""
            SELECT COUNT(p.id) > 0
            FROM StudentParticipation p
                LEFT JOIN p.team.students ts
            WHERE p.exercise.course.id = :courseId
                AND (p.student.id = :studentId
                    OR ts.id = :studentId)
            """)
    boolean existsByCourseIdAndStudentId(@Param("courseId") long courseId, @Param("studentId") long studentId);

    // NOTE: in an exam there is only one submission for file upload, text, modeling and quiz and there is no team support
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.ExamGradeScoreDTO(p.id, u.id, ex.id, r.score, ex.maxPoints, ex.includedInOverallScore)
            FROM StudentParticipation p
                JOIN p.student u
                JOIN p.exercise ex
                JOIN p.submissions s
                JOIN s.results r
            WHERE ex.exerciseGroup.exam.id = :examId
                AND p.testRun = FALSE
                AND p.student.id IN :studentIds
                AND r.rated = TRUE
                AND (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r.submission.participation.exercise) <> ProgrammingExercise AND r.successful = TRUE))
                AND r.completionDate IS NOT NULL
                AND r.score IS NOT NULL
                AND s.submissionDate IS NOT NULL
                AND s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p)
                AND r.completionDate = (SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r2.submission.participation.exercise) <> ProgrammingExercise AND r2.successful = TRUE)))
            """)
    Set<ExamGradeScoreDTO> findGradesByExamIdAndStudentIds(long examId, Set<Long> studentIds);

    /**
     * @param examId    the exam to score
     * @param studentId the student whose grades to read
     * @return the student's awarded grades
     */
    default Set<ExamGradeScoreDTO> findGradesByExamIdAndStudentId(long examId, long studentId) {
        return findGradesByExamIdAndStudentIds(examId, Set.of(studentId));
    }

    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.ExamGradeScoreDTO(p.id, u.id, ex.id, r.score, ex.maxPoints, ex.includedInOverallScore)
            FROM StudentParticipation p
                JOIN p.student u
                JOIN p.exercise ex
                JOIN p.submissions s
                LEFT JOIN s.results r ON (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                    OR (TYPE(ex) <> ProgrammingExercise AND r.successful = TRUE))
            WHERE ex.exerciseGroup.exam.id = :examId
                AND p.testRun = TRUE
                AND p.student.id = :studentId
                AND s.submissionDate IS NOT NULL
                AND s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p)
                AND NOT EXISTS (
                    SELECT 1 FROM Result newer
                    WHERE newer.submission = s
                        AND (newer.assessmentType IS NULL OR newer.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(ex) <> ProgrammingExercise AND newer.successful = TRUE))
                        AND (
                            (r.completionDate IS NULL AND newer.completionDate IS NOT NULL)
                            OR newer.completionDate > r.completionDate
                            OR ((newer.completionDate = r.completionDate OR (newer.completionDate IS NULL AND r.completionDate IS NULL)) AND newer.id > r.id)
                        )
                )
            """)
    Set<ExamGradeScoreDTO> findGradesByExamIdAndStudentIdForTestRun(@Param("examId") long examId, @Param("studentId") long studentId);

    // NOTE: in an exam there is only one submission for file upload, text, modeling and quiz and there is no team support
    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.exercise.dto.ExamGradeScoreDTO(p.id, u.id, ex.id, r.score, ex.maxPoints, ex.includedInOverallScore)
            FROM StudentParticipation p
                JOIN p.student u
                JOIN p.exercise ex
                JOIN p.submissions s
                JOIN s.results r
            WHERE ex.exerciseGroup.exam.id = :examId
                AND p.testRun = FALSE
                AND p.student IS NOT NULL
                AND r.rated = TRUE
                AND (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r.submission.participation.exercise) <> ProgrammingExercise AND r.successful = TRUE))
                AND r.completionDate IS NOT NULL
                AND r.score IS NOT NULL
                AND s.submissionDate IS NOT NULL
                AND s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p)
                AND r.completionDate = (SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA OR (TYPE(r2.submission.participation.exercise) <> ProgrammingExercise AND r2.successful = TRUE)))
            """)
    Set<ExamGradeScoreDTO> findGradesByExamId(@Param("examId") long examId);

    @Query("""
            SELECT p
            FROM StudentParticipation p
            WHERE p.exercise.course.id = :courseId
                AND p.team.shortName = :teamShortName
            """)
    List<StudentParticipation> findAllByCourseIdAndTeamShortName(@Param("courseId") long courseId, @Param("teamShortName") String teamShortName);

    List<StudentParticipation> findByTeamId(long teamId);

    @EntityGraph(type = LOAD, attributePaths = "submissions.results")
    Optional<StudentParticipation> findWithEagerResultsByExerciseIdAndStudentIdAndTestRun(long exerciseId, long studentId, boolean testRun);

    @EntityGraph(type = LOAD, attributePaths = "submissions.results")
    Optional<StudentParticipation> findWithEagerResultsByExerciseIdAndTeamId(long exerciseId, long teamId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.exercise ex
                LEFT JOIN FETCH ex.course
                LEFT JOIN FETCH ex.exerciseGroup exerciseGroup
                LEFT JOIN FETCH exerciseGroup.exam exam
                LEFT JOIN FETCH exam.course
                LEFT JOIN FETCH p.student
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
            """)
    Optional<StudentParticipation> findWithEagerExerciseContextByExerciseIdAndStudentId(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    Optional<StudentParticipation> findFirstByExerciseIdAndStudentIdOrderByIdDesc(long exerciseId, long studentId);

    /**
     * The attempts in use by the student's participations for an exercise on one side of the test run divide.
     * <p>
     * The table is unique on (student_id, exercise_id, attempt), so a second participation for the
     * same student and exercise - a test run next to a graded attempt - needs an attempt that the other side does not
     * use. A participation without the flag counts as graded.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @param testRun    whether to read the attempts of the test run participations or of the graded ones
     * @return the attempts in use on that side, empty when the student has no such participation for the exercise
     */
    @Query("""
            SELECT participation.attempt
            FROM StudentParticipation participation
            WHERE participation.exercise.id = :exerciseId
                AND participation.student.id = :studentId
                AND COALESCE(participation.testRun, FALSE) = :testRun
            """)
    Set<Integer> findAttemptsByExerciseIdAndStudentIdAndTestRun(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId, @Param("testRun") boolean testRun);

    // Start and autosave must use the same row. Prefer an explicit flag over a legacy null (graded only),
    // then the lowest id as in the migration. Select the id before joining submissions to avoid paging a collection fetch.
    String PREFERRED_PARTICIPATION = """
            WHERE p.id = (
                SELECT COALESCE(MIN(CASE WHEN candidate.testRun IS NOT NULL THEN candidate.id END), MIN(candidate.id))
                FROM StudentParticipation candidate
                WHERE candidate.exercise.id = :exerciseId
                    AND candidate.student.id = :studentId
                    AND COALESCE(candidate.testRun, FALSE) = :testRun
            )
            """;

    /**
     * The student's graded or practice participation in an exercise, as far as saving a submission needs it.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @param testRun    whether to look for the test run participation
     * @return the projected participation, or empty when the student has none
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO(
                p.id, p.initializationState, p.initializationDate, p.individualDueDate, COALESCE(p.testRun, FALSE), p.presentationScore)
            FROM StudentParticipation p
            """ + PREFERRED_PARTICIPATION)
    Optional<StudentParticipationSubmitTargetDTO> findSubmitTargetByExerciseIdAndStudentIdAndTestRun(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId,
            @Param("testRun") boolean testRun);

    /**
     * The student's newest participation in an exercise, as far as saving a submission needs it.
     * <p>
     * A practice exam can be taken more than once, so the caller asks for the first row of a descending order rather than
     * matching a maximum in a subquery. Ordering by id as well breaks a tie between two attempts that share an
     * initialization date, which the greatest id resolves the same way a MAX would.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @param pageable   the page to read, {@code PageRequest.of(0, 1)} for the newest
     * @return the projected participations, newest first
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO(
                p.id, p.initializationState, p.initializationDate, p.individualDueDate, COALESCE(p.testRun, FALSE), p.presentationScore)
            FROM StudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
            ORDER BY p.initializationDate DESC, p.id DESC
            """)
    List<StudentParticipationSubmitTargetDTO> findLatestSubmitTargetsByExerciseIdAndStudentId(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId,
            Pageable pageable);

    /**
     * The student's newest participation in an exercise, as far as saving a submission needs it.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @return the projected participation, or empty when the student has none
     */
    default Optional<StudentParticipationSubmitTargetDTO> findLatestSubmitTargetByExerciseIdAndStudentId(long exerciseId, long studentId) {
        return findLatestSubmitTargetsByExerciseIdAndStudentId(exerciseId, studentId, PageRequest.of(0, 1)).stream().findFirst();
    }

    /**
     * A team's participation in an exercise, as far as saving a submission needs it.
     *
     * @param exerciseId the id of the exercise
     * @param teamId     the id of the team
     * @return the projected participation, or empty when the team has none
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO(
                p.id, p.initializationState, p.initializationDate, p.individualDueDate, COALESCE(p.testRun, FALSE), p.presentationScore)
            FROM StudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND p.team.id = :teamId
            """)
    Optional<StudentParticipationSubmitTargetDTO> findSubmitTargetByExerciseIdAndTeamId(@Param("exerciseId") long exerciseId, @Param("teamId") long teamId);

    /**
     * The id of the student's most recently initialized participation in an exercise.
     * <p>
     * Read on its own so the fetch join below can be addressed by id: pairing a collection fetch with a page limit
     * makes Hibernate apply the limit in memory, and matching a maximum in a subquery is what the query guidelines ask
     * callers to avoid. Ordering by id as well breaks a tie between two participations sharing an initialization date.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @param pageable   the page to read, {@code PageRequest.of(0, 1)} for the newest
     * @return the ids of the student's participations, newest first
     */
    @Query("""
            SELECT p.id
            FROM StudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
            ORDER BY p.initializationDate DESC, p.id DESC
            """)
    List<Long> findLatestIdsByExerciseIdAndStudentId(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId, Pageable pageable);

    /**
     * A participation with its submissions, by id.
     * <p>
     * No SELECT DISTINCT - Hibernate de-duplicates a fetch join itself, and passing DISTINCT through to SQL would sort
     * rows carrying the whole exercise and course.
     *
     * @param participationId the id of the participation
     * @return the participation, or empty when there is none with that id
     */
    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
            WHERE p.id = :participationId
            """)
    Optional<StudentParticipation> findWithSubmissionsById(@Param("participationId") long participationId);

    /**
     * The student's most recently initialized participation in an exercise, with its submissions.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @return the participation, or empty when the student has none
     */
    default Optional<StudentParticipation> findLatestWithEagerSubmissionsByExerciseIdAndStudentId(long exerciseId, long studentId) {
        return findLatestIdsByExerciseIdAndStudentId(exerciseId, studentId, PageRequest.of(0, 1)).stream().findFirst().flatMap(this::findWithSubmissionsById);
    }

    /**
     * The student's graded or practice participation in an exercise, with its submissions and the exercise context.
     * <p>
     * The exercise, its course and the exercise group with its exam are fetched because each of those hops is a
     * {@code @ManyToOne} and therefore eager: leaving them out does not avoid reading them, it turns them into one
     * secondary select each. No SELECT DISTINCT - Hibernate de-duplicates a fetch join itself, and passing DISTINCT
     * through to SQL would sort rows carrying the whole exercise and course, problem statement included.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @param testRun    whether to look for the test run participation
     * @return the participation, or empty when the student has none
     */
    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH p.exercise ex
                LEFT JOIN FETCH ex.course
                LEFT JOIN FETCH ex.exerciseGroup exerciseGroup
                LEFT JOIN FETCH exerciseGroup.exam exam
                LEFT JOIN FETCH exam.course
                LEFT JOIN FETCH p.student
            """ + PREFERRED_PARTICIPATION)
    Optional<StudentParticipation> findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId,
            @Param("testRun") boolean testRun);

    @Query("""
            SELECT p
            FROM StudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND p.team.id = :teamId
            """)
    Optional<StudentParticipation> findOneByExerciseIdAndTeamId(@Param("exerciseId") long exerciseId, @Param("teamId") long teamId);

    /**
     * A team's participation in an exercise, with its submissions and the team members.
     * <p>
     * No SELECT DISTINCT over the two collection joins: Hibernate de-duplicates a fetch join itself, and passing
     * DISTINCT through to SQL would sort every selected column.
     *
     * @param exerciseId the id of the exercise
     * @param teamId     the id of the team
     * @return the participation, or empty when the team has none
     */
    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
            WHERE p.exercise.id = :exerciseId
                AND p.team.id = :teamId
            """)
    Optional<StudentParticipation> findWithEagerSubmissionsAndTeamStudentsByExerciseIdAndTeamId(@Param("exerciseId") long exerciseId, @Param("teamId") long teamId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
            WHERE p.id = :participationId
            """)
    Optional<StudentParticipation> findByIdWithEagerTeamStudents(@Param("participationId") long participationId);

    @EntityGraph(attributePaths = { "student", "team.students", "exercise.course", "exercise.exerciseGroup.exam.course" })
    Optional<StudentParticipation> findEditorContextById(long id);

    @Query("""
            SELECT COUNT(p) > 0
            FROM StudentParticipation p
                LEFT JOIN p.team.students u
                LEFT JOIN p.student s
            WHERE p.id = :participationId
                AND (s.login = :login
                    OR u.login = :login)
            """)
    boolean existsByIdAndParticipatingStudentLogin(@Param("participationId") long participationId, @Param("login") String login);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = :testRun
            """)
    List<StudentParticipation> findByExerciseIdAndTestRunWithEagerSubmissionsResult(@Param("exerciseId") long exerciseId, @Param("testRun") boolean testRun);

    /**
     * Get all participations of an exercise with their submissions, the results of those submissions and the participant.
     * <p>
     * Deliberately does <em>not</em> fetch {@code r.feedbacks}: callers select a single relevant result per participation and would discard the feedbacks of every other result.
     * Fetch-joining three collections ({@code submissions}, {@code results}, {@code feedbacks}) multiplies the row count by the feedback fan-out (~18x in production) for rows
     * that are thrown away. Hydrate the selected results afterwards via {@code ResultRepository#findResultsWithFeedbacksAndAssessorByIdIn}.
     * <p>
     * {@code student} and {@code team} are fetched explicitly because they are {@code @ManyToOne} (i.e. eager) and would otherwise cost one extra select per participation.
     *
     * @param exerciseId the id of the exercise
     * @param testRun    whether to return test run participations
     * @return the participations with eagerly loaded submissions, results and participant
     */
    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.student
                LEFT JOIN FETCH p.team
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = :testRun
            """)
    Set<StudentParticipation> findByExerciseIdAndTestRunWithEagerSubmissionsResultsAndParticipant(@Param("exerciseId") long exerciseId, @Param("testRun") boolean testRun);

    /**
     * Reads only recipient delivery fields and scores needed to publish completed assessments, including all team members.
     * No participation, team, submission, result or user entities are initialized.
     *
     * @param exerciseId the exercise whose assessments are published
     * @return recipients and scores for completed assessments outside test runs
     */
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.exercise.dto.AssessmentPublicationRecipientDTO(
                recipient.id, r.score, recipient.login, recipient.email, recipient.langKey, recipient.firstName, recipient.lastName, recipient.isTestUser)
            FROM StudentParticipation p
                LEFT JOIN p.team team
                LEFT JOIN team.students teamStudent
                JOIN User recipient ON recipient.id = COALESCE(p.student.id, teamStudent.id)
                JOIN p.submissions s
                JOIN s.results r
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                AND (TYPE(p.exercise) <> ProgrammingExercise OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
                AND r.id = (
                    SELECT MAX(r2.id)
                    FROM Submission s2 JOIN s2.results r2
                    WHERE s2.participation = p
                      AND r2.completionDate IS NOT NULL
                      AND (TYPE(p.exercise) <> ProgrammingExercise OR r2.assessmentType IS NULL
                          OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
                )
            """)
    Set<AssessmentPublicationRecipientDTO> findAssessmentPublicationRecipients(@Param("exerciseId") long exerciseId);

    /**
     * Get all participations for an exercise with each latest completed {@link AssessmentType#AUTOMATIC} result and feedbacks (determined by id).
     *
     * @param exerciseId Exercise id.
     * @return participations for exercise.
     */
    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
            WHERE p.exercise.id = :exerciseId
                AND (r.id = (
                    SELECT MAX(r2.id)
                    FROM Submission s2 JOIN s2.results r2
                    WHERE s2.participation = p
                      AND r2.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                      AND r2.completionDate IS NOT NULL
                ))
            """)
    List<StudentParticipation> findByExerciseIdWithLatestAutomaticResultAndFeedbacks(@Param("exerciseId") long exerciseId);

    /**
     * Get all participations without individual due date for an exercise with each latest completed {@link AssessmentType#AUTOMATIC} result and feedbacks (determined by id).
     *
     * @param exerciseId Exercise id.
     * @return participations for the exercise.
     */
    default List<StudentParticipation> findByExerciseIdWithLatestAutomaticResultAndFeedbacksWithoutIndividualDueDate(long exerciseId) {
        return findByExerciseIdWithLatestAutomaticResultAndFeedbacks(exerciseId).stream().filter(participation -> participation.getIndividualDueDate() == null).toList();
    }

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
            WHERE p.id = :participationId
                AND r.id = (
                    SELECT MAX(r2.id)
                    FROM Submission s2 JOIN s2.results r2
                    WHERE s2.participation = p
                        AND r2.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                        AND r2.completionDate IS NOT NULL
                )
            """)
    Optional<StudentParticipation> findByIdWithLatestAutomaticResultAndFeedbacks(@Param("participationId") long participationId);

    // Manual result can either be from type MANUAL or SEMI_AUTOMATIC
    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
            WHERE p.exercise.id = :exerciseId
                AND (r.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL
                    OR r.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
            """)
    List<StudentParticipation> findByExerciseIdWithManualResultAndFeedbacks(@Param("exerciseId") long exerciseId);

    default List<StudentParticipation> findByExerciseIdWithManualResultAndFeedbacksWithoutIndividualDueDate(long exerciseId) {
        return findByExerciseIdWithManualResultAndFeedbacks(exerciseId).stream().filter(participation -> participation.getIndividualDueDate() == null).toList();
    }

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
            WHERE p.id = :participationId
                AND (r.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL
                    OR r.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
            """)
    Optional<StudentParticipation> findByIdWithManualResultAndFeedbacks(@Param("participationId") long participationId);

    /**
     * The student's participations in an exercise, as far as the exam submission gate needs them.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @return one row per participation, graded before test run and newest first, the order in which the save resolves the
     *         participation it writes, carrying the id of one existing submission if there is one
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.ExamSubmissionGateDTO(
                participation.id, MIN(submission.id), participation.initializationState, participation.initializationDate, participation.individualDueDate,
                participation.testRun, student.id, student.login, student.firstName, student.lastName)
            FROM StudentParticipation participation
                JOIN participation.student student
                LEFT JOIN participation.submissions submission
            WHERE participation.exercise.id = :exerciseId
                AND student.id = :studentId
            GROUP BY participation.id, participation.initializationState, participation.initializationDate, participation.individualDueDate, participation.testRun,
                student.id, student.login, student.firstName, student.lastName
            ORDER BY participation.testRun ASC, participation.initializationDate DESC, participation.id DESC
            """)
    List<ExamSubmissionGateDTO> findExamSubmissionGateByExerciseIdAndStudentId(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    /**
     * The same rows as {@link #findExamSubmissionGateByExerciseIdAndStudentId} for a team exercise, where the
     * participation belongs to a team rather than to a student. The student fields are those of the team owner.
     *
     * @param exerciseId the id of the exercise
     * @param teamId     the id of the team
     * @return one row per participation, carrying the id of one existing submission if there is one
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.ExamSubmissionGateDTO(
                participation.id, MIN(submission.id), participation.initializationState, participation.initializationDate, participation.individualDueDate,
                participation.testRun, owner.id, owner.login, owner.firstName, owner.lastName)
            FROM StudentParticipation participation
                JOIN participation.team team
                LEFT JOIN team.owner owner
                LEFT JOIN participation.submissions submission
            WHERE participation.exercise.id = :exerciseId
                AND team.id = :teamId
            GROUP BY participation.id, participation.initializationState, participation.initializationDate, participation.individualDueDate, participation.testRun,
                owner.id, owner.login, owner.firstName, owner.lastName
            ORDER BY participation.testRun ASC, participation.id ASC
            """)
    List<ExamSubmissionGateDTO> findExamSubmissionGateByExerciseIdAndTeamId(@Param("exerciseId") long exerciseId, @Param("teamId") long teamId);

    @Query("""
            SELECT p
            FROM StudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
            """)
    List<StudentParticipation> findByExerciseIdAndStudentId(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    @Query("""
            SELECT p.exercise.id, p.id, p.attempt, p.practiceStudentExamId, p.initializationState
            FROM StudentParticipation p
            WHERE p.exercise.id IN :exerciseIds
                AND p.student.id = :studentId
            ORDER BY p.initializationDate DESC, p.id DESC
            """)
    List<PracticeExamAttemptDTO> findPracticeExamAttempts(Collection<Long> exerciseIds, long studentId);

    /**
     * Only the links of the current attempt can satisfy a retry of partially completed practice setup.
     *
     * @param studentExamId the attempt being started
     * @param states        states that have completed initialization
     * @param latestIds     the current submission target for each exercise
     * @return the exercise IDs already initialized for this attempt
     */
    @Query("""
            SELECT p.exercise.id
            FROM StudentExam se
                JOIN se.studentParticipations p
            WHERE se.id = :studentExamId
                AND p.initializationState IN :states
                AND p.id IN :latestIds
            """)
    Set<Long> findInitializedExerciseIdsForAttempt(long studentExamId, Collection<InitializationState> states, Collection<Long> latestIds);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentParticipation p
            SET p.initializationState = FINISHED
            WHERE p.id IN :previousIds
                AND p.student.id = :studentId
                AND p.exercise.id = :exerciseId
                AND (p.initializationState IS NULL OR p.initializationState <> FINISHED)
            """)
    void finishPreviousAttempts(List<Long> previousIds, long studentId, long exerciseId);

    /**
     * Publish a practice participation together with its first submission or Git token. A concurrent start that loses the unique
     * insert can then reuse the complete participation without creating another submission. Finish only the
     * registrations seen before the insert, so a concurrent start cannot be finished by this update.
     *
     * @param participation new participation, with the test run flag and the attempt number already set
     * @param previousIds   the learner's prior participation ids for this exercise that have to be finished
     * @param complete      store the initial submission, or the Git token for a programming attempt
     * @return the newly inserted participation
     */
    @Transactional // ok because the insert, the initial submission or token and the transition of the previous attempts must succeed together
    default StudentParticipation insertPracticeExamAttempt(StudentParticipation participation, List<Long> previousIds, Consumer<StudentParticipation> complete) {
        var inserted = saveAndFlush(participation);
        complete.accept(inserted);
        if (!previousIds.isEmpty()) {
            finishPreviousAttempts(previousIds, getArbitraryValueElseThrow(participation.getStudent()).getId(), participation.getExercise().getId());
        }
        return inserted;
    }

    @Query("""
            SELECT DISTINCT p.exercise.id
            FROM StudentParticipation p
            WHERE p.exercise.id IN :exerciseIds
                AND p.student.id = :studentId
                AND p.testRun = :testRun
                AND p.initializationState IN :states
            """)
    Set<Long> findInitializedExerciseIds(Collection<Long> exerciseIds, long studentId, boolean testRun, Collection<InitializationState> states);

    @Query("""
            SELECT p.exercise.id, p.student.id
            FROM StudentParticipation p
            WHERE p.exercise.id IN :exerciseIds
                AND p.student.id IS NOT NULL
                AND p.testRun = FALSE
                AND p.initializationState IN :states
            """)
    List<StartedExerciseDTO> findStartedStudents(Collection<Long> exerciseIds, Collection<InitializationState> states);

    // Do not join the exercise again, or repeat the submission text/model for every correction.
    @EntityGraph(attributePaths = { "student", "submissions.id" })
    List<StudentParticipation> findForDetailsByExerciseIdAndStudentId(long exerciseId, long studentId);

    @EntityGraph(attributePaths = { "student", "team.owner", "team.students", "submissions.id" })
    List<StudentParticipation> findForDetailsByExerciseIdAndTeamStudentsIdOrExerciseIdAndStudentId(long exerciseId, long memberId, long practiceExerciseId, long studentId);

    record VisibleResult(long submissionId, DetailedResultDTO result) {
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository$VisibleResult(r.submission.id,
                new de.tum.cit.aet.artemis.exercise.dto.DetailedResultDTO(r.id, r.completionDate, r.successful, r.score, COALESCE(r.rated, FALSE),
                    null, r.assessmentType, r.correctionRound, r.hasComplaint, r.testCaseCount, r.passedTestCaseCount, r.codeIssueCount, r.exerciseId))
            FROM Result r
            WHERE r.submission.id IN :submissionIds AND (
                :allResults = TRUE OR (:completed = TRUE AND r.completionDate IS NOT NULL)
                OR (:automatic = TRUE AND r.completionDate IS NOT NULL AND r.assessmentType IN (AUTOMATIC, AUTOMATIC_ATHENA))
                OR (:athena = TRUE AND r.assessmentType = AUTOMATIC_ATHENA))
            ORDER BY r.id
            """)
    List<VisibleResult> findVisibleResults(Set<Long> submissionIds, boolean allResults, boolean completed, boolean automatic, boolean athena);

    /**
     * Loads the participations included in a team's assignment update, including the members, submissions and results.
     *
     * @param exerciseId the exercise being updated
     * @param teamId     the team receiving the assignment
     * @return the team's participations in the exercise
     */
    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
                LEFT JOIN FETCH p.submissions sub
                LEFT JOIN FETCH sub.results
            WHERE p.exercise.id = :exerciseId
                AND t.id = :teamId
            """)
    List<StudentParticipation> findWithTeamStudentsAndSubmissionsAndResultsByExerciseIdAndTeamId(@Param("exerciseId") long exerciseId, @Param("teamId") long teamId);

    // NOTE: we should not fetch too elements here so we leave out feedback and test cases, otherwise the query will be very slow
    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
                AND p.testRun = :testRun
                AND (
                    r.id = (
                        SELECT MAX(r2.id)
                        FROM Submission s2 JOIN s2.results r2
                        WHERE s2.participation = p
                    )
                    OR r.id IS NULL
                )
            """)
    Optional<StudentParticipation> findByExerciseIdAndStudentIdAndTestRunWithLatestResult(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId,
            @Param("testRun") boolean testRun);

    // As in Submission.getResultForCorrectionRound, the lowest result id wins when a round has duplicates.
    @Query("""
            SELECT submission.id
            FROM StudentParticipation p
                JOIN p.submissions submission
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND (:correctionRound = 0 OR EXISTS (
                    SELECT previous.id
                    FROM Result previous
                    WHERE previous.id = (
                        SELECT MIN(candidate.id)
                        FROM submission.results candidate
                        WHERE candidate.correctionRound = :correctionRound - 1
                            AND (candidate.assessmentType IS NULL OR candidate.assessmentType NOT IN (
                                de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC,
                                de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            ))
                    )
                        AND previous.assessor.id <> :assessorId
                ))
                AND 0L = (
                    SELECT COUNT(r2)
                    FROM Result r2
                    WHERE r2.assessor IS NOT NULL
                        AND (r2.rated IS NULL OR r2.rated = FALSE)
                        AND r2.submission = submission
                )
                AND :correctionRound = (
                    SELECT COUNT(r)
                    FROM Result r
                    WHERE r.assessor IS NOT NULL
                        AND r.rated = TRUE
                        AND r.submission = submission
                        AND r.completionDate IS NOT NULL
                        AND r.assessmentType IN (
                            de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL,
                            de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC
                        )
                        AND (p.exercise.dueDate IS NULL OR r.submission.submissionDate <= p.exercise.dueDate)
                )
                AND :correctionRound = (
                    SELECT COUNT(prs)
                    FROM Submission s2 JOIN s2.results prs
                    WHERE s2.participation = p
                      AND prs.assessmentType IN (
                            de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL,
                            de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC
                        )
                )
                AND submission.submitted = TRUE
                AND submission.id = (SELECT MAX(s3.id) FROM p.submissions s3)
            """)
    List<Long> findExamAssessmentCandidateIds(long exerciseId, int correctionRound, long assessorId);

    @Query("""
            SELECT s.id, (p.exercise.dueDate IS NULL OR s.submissionDate IS NOT NULL AND s.submissionDate < COALESCE(p.individualDueDate, p.exercise.dueDate))
            FROM StudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.id = :exerciseId
                AND (p.individualDueDate IS NULL OR p.individualDueDate <= :now)
                AND p.testRun = FALSE
                AND NOT EXISTS (
                    SELECT prs
                    FROM Submission s2 JOIN s2.results prs
                    WHERE s2.participation = p
                      AND prs.assessmentType IN (
                          de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL,
                          de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC
                      )
                )
                AND s.submitted = TRUE
                AND s.id = (SELECT MAX(s3.id) FROM p.submissions s3)
            """)
    List<AssessmentCandidateDTO> findCourseAssessmentCandidates(long exerciseId, ZonedDateTime now);

    @Query("""
            SELECT p
            FROM Participation p
                LEFT JOIN FETCH p.submissions s
            WHERE p.id = :participationId
            """)
    Optional<StudentParticipation> findWithEagerSubmissionsById(@Param("participationId") long participationId);

    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
            WHERE p.id = :participationId
            """)
    Optional<StudentParticipation> findWithEagerResultsById(@Param("participationId") long participationId);

    @Query("""
            SELECT COUNT(user) > 0
            FROM User user
                INNER JOIN StudentParticipation participation ON user.login = :login AND participation.id = :participationId
                LEFT JOIN participation.student student
                LEFT JOIN participation.team team
                LEFT JOIN team.students teamStudent
            WHERE student = user OR teamStudent = user
            """)
    boolean isOwnerOfStudentParticipation(@Param("login") String login, @Param("participationId") long participationId);

    @EntityGraph(type = LOAD, attributePaths = { "submissions", "submissions.results", "submissions.results.assessor" })
    List<StudentParticipation> findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseId(long exerciseId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.assessor a
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
            """)
    Set<StudentParticipation> findAllWithEagerSubmissionsAndEagerResultsAndEagerAssessorByExerciseIdIgnoreTestRuns(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results sr
                LEFT JOIN FETCH sr.feedbacks
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
            WHERE p.id = :participationId
            """)
    Optional<StudentParticipation> findWithEagerSubmissionsResultsFeedbacksById(@Param("participationId") long participationId);

    @Query("""
            SELECT p.id
            FROM StudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND (LOWER(p.student.firstName) LIKE CONCAT('%', LOWER(CAST(:partialStudentName AS string)), '%') OR LOWER(p.student.lastName) LIKE CONCAT('%', LOWER(CAST(:partialStudentName AS string)), '%'))
                AND EXISTS (
                    SELECT r.id
                    FROM Result r
                    WHERE r.submission.participation = p
                        AND r.completionDate IS NOT NULL
                )
            """)
    List<Long> findIdsByExerciseIdAndStudentName(@Param("exerciseId") long exerciseId, @Param("partialStudentName") String partialStudentName, Pageable pageable);

    @EntityGraph(type = LOAD, attributePaths = { "submissions", "submissions.results" })
    List<StudentParticipation> findStudentParticipationWithSubmissionsAndResultsByIdIn(List<Long> ids);

    @Query("""
            SELECT COUNT(p)
            FROM StudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND (LOWER(p.student.firstName) LIKE CONCAT('%', LOWER(CAST(:partialStudentName AS string)), '%')
                    OR LOWER(p.student.lastName) LIKE CONCAT('%', LOWER(CAST(:partialStudentName AS string)), '%'))
                AND EXISTS (
                    SELECT r.id
                    FROM Result r
                    WHERE r.submission.participation = p
                        AND r.completionDate IS NOT NULL
                )
            """)
    long countByExerciseIdAndStudentName(@Param("exerciseId") long exerciseId, @Param("partialStudentName") String partialStudentName);

    /**
     * Retrieves a paginated list of {@link StudentParticipation} entities associated with a specific exercise,
     * and optionally filtered by a partial student name. The entities are fetched with eager loading of submissions and results.
     *
     * @param exerciseId         the ID of the exercise.
     * @param partialStudentName the partial name of the student to filter by (can be empty or null to include all students).
     * @param pageable           the pagination information.
     * @return a paginated list of {@link StudentParticipation} entities associated with the specified exercise and student name filter.
     *         If no entities are found, returns an empty page.
     */
    default Page<StudentParticipation> findAllWithEagerSubmissionsAndResultsByExerciseId(long exerciseId, String partialStudentName, Pageable pageable) {
        List<Long> ids = findIdsByExerciseIdAndStudentName(exerciseId, partialStudentName, pageable);
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }
        List<StudentParticipation> result = findStudentParticipationWithSubmissionsAndResultsByIdIn(ids);
        Map<Long, StudentParticipation> resultById = result.stream().collect(toMap(StudentParticipation::getId, participation -> participation));
        List<StudentParticipation> orderedResult = ids.stream().map(resultById::get).filter(Objects::nonNull).toList();
        return new PageImpl<>(orderedResult, pageable, countByExerciseIdAndStudentName(exerciseId, partialStudentName));
    }

    /**
     * Retrieves all distinct `StudentParticipation` entities for a specific exercise,
     * filtered by their latest submission and an optional minimum official score.
     * The method fetches the related student and team data.
     *
     * <p>
     * The method ensures that:
     * <ul>
     * <li>Only participations belonging to the specified exercise are retrieved.</li>
     * <li>Participations marked as a test run are excluded.</li>
     * <li>Only the latest submission for each participation is considered.</li>
     * <li>A positive minimum score is checked against the latest rated result other than Athena feedback.</li>
     * </ul>
     *
     * @param exerciseId   the ID of the exercise for which to retrieve participations.
     * @param minimumScore the minimum official score, or zero to include submissions without a score
     * @return a list of distinct `StudentParticipation` entities matching the criteria.
     */
    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                JOIN p.submissions s
                LEFT JOIN s.results r ON :minimumScore <> 0 AND r.score >= :minimumScore
                LEFT JOIN FETCH p.student
                LEFT JOIN FETCH p.team
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND s.id = (SELECT MAX(s2.id) FROM p.submissions s2)
                AND (:minimumScore = 0 OR r.id = (
                    SELECT MAX(r2.id) FROM Result r2
                    WHERE r2.submission = s AND r2.rated = TRUE
                        AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
                ))
            """)
    List<StudentParticipation> findAllForPlagiarism(@Param("exerciseId") long exerciseId, @Param("minimumScore") int minimumScore);

    /**
     * Fetch the latest participation data only for the given visible exercises.
     *
     * @param userId    dashboard viewer
     * @param exercises visible exercises keyed by ID
     * @return individual and team rows for the viewer
     */
    default List<DashboardParticipationRowDTO> findDashboardRows(long userId, Map<Long, Exercise> exercises) {
        var idsByMode = exercises.values().stream().collect(Collectors.groupingBy(Exercise::getMode, Collectors.mapping(Exercise::getId, Collectors.toSet())));
        List<DashboardParticipationRowDTO> rows = new ArrayList<>();
        if (idsByMode.containsKey(ExerciseMode.INDIVIDUAL)) {
            rows.addAll(findIndividualDashboardRows(userId, idsByMode.get(ExerciseMode.INDIVIDUAL)));
        }
        if (idsByMode.containsKey(ExerciseMode.TEAM)) {
            rows.addAll(findTeamDashboardRows(userId, idsByMode.get(ExerciseMode.TEAM)));
        }
        return rows;
    }

    // Keep individual and team membership reads separate so each uses its own index. The latest candidate
    // predicates mirror the entity reads below, without selecting the exercise a second time.
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.DashboardParticipationRowDTO(
                NEW de.tum.cit.aet.artemis.exercise.dto.ParticipationOverviewRowDTO(
                    p.exercise.id, p.id, TYPE(p), p.initializationState, p.initializationDate, p.testRun,
                    p.individualDueDate, p.presentationScore, TREAT(p AS ProgrammingExerciseStudentParticipation).repositoryUri,
                    s.id, s.submissionDate, s.submitted, s.type, programming.buildFailed,
                    r.id, r.completionDate, r.score, r.rated, r.successful, r.assessmentType,
                    r.codeIssueCount, r.testCaseCount, r.passedTestCaseCount),
                programming.commitHash)
            FROM StudentParticipation p
                LEFT JOIN p.submissions s
                LEFT JOIN ProgrammingSubmission programming ON programming.id = s.id
                LEFT JOIN s.results r
            WHERE p.student.id = :studentId AND p.testRun = FALSE
                AND p.exercise.id IN :exerciseIds
                AND (s.submissionDate IS NULL OR s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p))
                AND (r.completionDate IS NULL OR r.completionDate = COALESCE((
                    SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                        AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            OR (TYPE(p.exercise) <> ProgrammingExercise AND r2.successful = TRUE))
                ), r.completionDate))
            """)
    List<DashboardParticipationRowDTO> findIndividualDashboardRows(long studentId, Set<Long> exerciseIds);

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.DashboardParticipationRowDTO(
                NEW de.tum.cit.aet.artemis.exercise.dto.ParticipationOverviewRowDTO(
                    p.exercise.id, p.id, TYPE(p), p.initializationState, p.initializationDate, p.testRun,
                    p.individualDueDate, p.presentationScore, TREAT(p AS ProgrammingExerciseStudentParticipation).repositoryUri,
                    s.id, s.submissionDate, s.submitted, s.type, programming.buildFailed,
                    r.id, r.completionDate, r.score, r.rated, r.successful, r.assessmentType,
                    r.codeIssueCount, r.testCaseCount, r.passedTestCaseCount),
                programming.commitHash)
            FROM StudentParticipation p
                JOIN p.team.students teamStudent
                LEFT JOIN p.submissions s
                LEFT JOIN ProgrammingSubmission programming ON programming.id = s.id
                LEFT JOIN s.results r
            WHERE teamStudent.id = :studentId
                AND p.exercise.id IN :exerciseIds
                AND (s.submissionDate IS NULL OR s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p))
                AND (r.completionDate IS NULL OR r.completionDate = COALESCE((
                    SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                        AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            OR (TYPE(p.exercise) <> ProgrammingExercise AND r2.successful = TRUE))
                ), r.completionDate))
            """)
    List<DashboardParticipationRowDTO> findTeamDashboardRows(long studentId, Set<Long> exerciseIds);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.exercise ex
            WHERE p.student.id = :studentId
                AND p.exercise IN :exercises
                AND (p.testRun = FALSE OR :includeTestRuns = TRUE)
                AND (s.submissionDate IS NULL OR s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p))
                AND (r.completionDate IS NULL OR r.completionDate = COALESCE((
                    SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                        AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            OR (TYPE(ex) <> ProgrammingExercise AND r2.successful = TRUE))
                ), r.completionDate))
            """)
    Set<StudentParticipation> findByStudentIdAndIndividualExercisesWithLatestSubmissionLatestResult(@Param("studentId") long studentId,
            @Param("exercises") Collection<Exercise> exercises, @Param("includeTestRuns") boolean includeTestRuns);

    /**
     * Projects the requesting user's individual participations and the latest submission's visible-result candidates
     * for the course overview, plus the latest programming submission with a rated automatic result when it differs.
     * This preserves the student's automatic result while a newer manual submission is hidden. Each submission's
     * result side is bounded to the latest result, latest grade-relevant result, and latest rated automatic fallback.
     * The grade-relevant candidate preserves a released manual grade while a later Athena request is pending or failed, and neither fallback is the
     * automatic result of a build that is still running (no completion date yet), so the previous grade stays a candidate during a rebuild. Unlike the
     * entity fetch used by the deprecated dashboard, this selects only the programming participation's clone URL from
     * subtype-specific data and selects no student, team, feedback, or exercise entity.
     *
     * @param studentId       the requesting user
     * @param exerciseIds     the visible exercises, including individual practice on team exercises
     * @param includeTestRuns whether practice participations should be included
     * @return flat rows grouped by the overview service
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.ParticipationOverviewRowDTO(
                participation.exercise.id,
                participation.id,
                TYPE(participation),
                participation.initializationState,
                participation.initializationDate,
                participation.testRun,
                participation.individualDueDate,
                participation.presentationScore,
                TREAT(participation AS ProgrammingExerciseStudentParticipation).repositoryUri,
                submission.id,
                submission.submissionDate,
                submission.submitted,
                submission.type,
                programmingSubmission.buildFailed,
                result.id,
                result.completionDate,
                result.score,
                result.rated,
                result.successful,
                result.assessmentType,
                result.codeIssueCount,
                result.testCaseCount,
                result.passedTestCaseCount)
            FROM StudentParticipation participation
                LEFT JOIN participation.submissions submission
                LEFT JOIN ProgrammingSubmission programmingSubmission ON programmingSubmission.id = submission.id
                LEFT JOIN submission.results result ON (programmingSubmission.id IS NULL OR result.assessmentType IS NULL
                    OR result.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
            WHERE participation.student.id = :studentId
                AND participation.exercise.id IN :exerciseIds
                AND (participation.testRun = FALSE OR :includeTestRuns = TRUE)
                AND (submission.submissionDate IS NULL OR submission.submissionDate = (
                    SELECT MAX(innerSubmission.submissionDate)
                    FROM Submission innerSubmission
                    WHERE innerSubmission.participation = participation
                ) OR (TYPE(participation.exercise) = ProgrammingExercise
                    AND EXISTS (
                        SELECT automaticResult.id
                        FROM Result automaticResult
                        WHERE automaticResult.submission = submission
                            AND (automaticResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR automaticResult.completionDate IS NOT NULL)
                            AND automaticResult.rated = TRUE
                            AND automaticResult.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                    )
                    AND NOT EXISTS (
                        SELECT newerSubmission.id
                        FROM Submission newerSubmission
                            JOIN newerSubmission.results newerAutomaticResult
                        WHERE newerSubmission.participation = participation
                            AND (newerAutomaticResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR newerAutomaticResult.completionDate IS NOT NULL)
                            AND newerAutomaticResult.rated = TRUE
                            AND newerAutomaticResult.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                            AND (newerSubmission.submissionDate > submission.submissionDate
                                OR newerSubmission.submissionDate = submission.submissionDate AND newerSubmission.id > submission.id)
                    )
                ))
                AND (result.id IS NULL
                    OR result.id = (
                        SELECT MAX(latestResult.id)
                        FROM Result latestResult
                        WHERE latestResult.submission = submission
                            AND (programmingSubmission.id IS NULL OR latestResult.assessmentType IS NULL
                                OR latestResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
                    )
                    OR result.id = (
                        SELECT MAX(latestRatedResult.id)
                        FROM Result latestRatedResult
                        WHERE latestRatedResult.submission = submission
                            AND (latestRatedResult.assessmentType IS NULL OR latestRatedResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR latestRatedResult.completionDate IS NOT NULL)
                            AND latestRatedResult.rated = TRUE
                            AND (latestRatedResult.assessmentType IS NULL
                                OR latestRatedResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                                OR (programmingSubmission.id IS NULL AND latestRatedResult.successful = TRUE))
                    )
                    OR result.id = (
                        SELECT MAX(latestAutomaticResult.id)
                        FROM Result latestAutomaticResult
                        WHERE latestAutomaticResult.submission = submission
                            AND (latestAutomaticResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR latestAutomaticResult.completionDate IS NOT NULL)
                            AND latestAutomaticResult.rated = TRUE
                            AND (latestAutomaticResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                                OR (programmingSubmission.id IS NULL AND latestAutomaticResult.successful = TRUE))
                            AND latestAutomaticResult.assessmentType IN (
                                de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC,
                                de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
                    ))
            """)
    List<ParticipationOverviewRowDTO> findIndividualRowsForCourseOverview(@Param("studentId") long studentId, @Param("exerciseIds") Collection<Long> exerciseIds,
            @Param("includeTestRuns") boolean includeTestRuns);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.exercise ex
                LEFT JOIN FETCH ex.course
                LEFT JOIN FETCH ex.exerciseGroup exerciseGroup
                LEFT JOIN FETCH exerciseGroup.exam exam
                LEFT JOIN FETCH exam.course
                LEFT JOIN FETCH p.student
            WHERE p.testRun = FALSE
                AND p.student.id = :studentId
                AND p.exercise IN :exercises
                AND (s.id = (SELECT MAX(s2.id) FROM p.submissions s2) OR s.id IS NULL)
            """)
    List<StudentParticipation> findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(@Param("studentId") long studentId,
            @Param("exercises") Collection<Exercise> exercises);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH p.exercise e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam
                LEFT JOIN FETCH p.student
            WHERE p.testRun = FALSE
                AND p.student.id = :studentId
                AND p.exercise IN :exercises
            """)
    List<StudentParticipation> findByStudentIdAndIndividualExercisesWithEagerSubmissionsIgnoreTestRuns(@Param("studentId") long studentId,
            @Param("exercises") List<Exercise> exercises);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                JOIN FETCH p.exercise ex
                LEFT JOIN FETCH ex.exerciseGroup eg
                LEFT JOIN FETCH eg.exam exam
                LEFT JOIN FETCH exam.course
                LEFT JOIN FETCH p.student
                LEFT JOIN FETCH r.assessor
            WHERE p.testRun = FALSE
                AND p.student.id = :studentId
                AND p.exercise IN :exercises
                AND (s.id = (SELECT MAX(s2.id) FROM p.submissions s2) OR s.id IS NULL)
            """)
    List<StudentParticipation> findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultAndAssessorIgnoreTestRuns(@Param("studentId") long studentId,
            @Param("exercises") List<Exercise> exercises);

    @Query("""
            SELECT DISTINCT p
            FROM StudentExam se
                JOIN se.exam e
                JOIN se.studentParticipations p
                LEFT JOIN FETCH p.exercise exercise
                LEFT JOIN FETCH exercise.exerciseGroup exerciseGroup
                LEFT JOIN FETCH exerciseGroup.exam
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.assessor
            WHERE p.testRun = FALSE
                AND se.id IN :studentExamId
                AND e.examMode <> de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                AND (s.id = (SELECT MAX(s2.id) FROM p.submissions s2) OR s.id IS NULL)
            """)
    List<StudentParticipation> findPracticeExamParticipationsByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultAndAssessorIgnoreTestRuns(
            @Param("studentExamId") long studentExamId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentExam se
                JOIN se.exam e
                JOIN se.studentParticipations p
                LEFT JOIN FETCH p.exercise exercise
                LEFT JOIN FETCH exercise.exerciseGroup exerciseGroup
                LEFT JOIN FETCH exerciseGroup.exam
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
            WHERE p.testRun = FALSE
                AND se.id IN :studentExamId
                AND e.examMode <> de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                AND (s.id = (SELECT MAX(s2.id) FROM p.submissions s2) OR s.id IS NULL)
            """)
    List<StudentParticipation> findPracticeExamParticipationsByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(
            @Param("studentExamId") long studentExamId);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.exercise e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam
                LEFT JOIN FETCH p.student
            WHERE p.testRun = TRUE
                AND p.student.id = :studentId
                AND p.exercise IN :exercises
            """)
    List<StudentParticipation> findTestRunParticipationsByStudentIdAndIndividualExercisesWithEagerSubmissionsResult(@Param("studentId") long studentId,
            @Param("exercises") List<Exercise> exercises);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH p.exercise e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam
                LEFT JOIN FETCH p.student
            WHERE p.testRun = TRUE
                AND p.student.id = :studentId
                AND p.exercise IN :exercises
            """)
    List<StudentParticipation> findTestRunParticipationsByStudentIdAndIndividualExercisesWithEagerSubmissions(@Param("studentId") long studentId,
            @Param("exercises") List<Exercise> exercises);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.exercise ex
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students teamStudent
            WHERE teamStudent.id = :studentId
                AND p.exercise IN :exercises
                AND (s.submissionDate IS NULL OR s.submissionDate = (SELECT MAX(s2.submissionDate) FROM Submission s2 WHERE s2.participation = p))
                AND (r.completionDate IS NULL OR r.completionDate = COALESCE((
                    SELECT MAX(r2.completionDate) FROM Result r2 WHERE r2.submission = s
                        AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            OR (TYPE(ex) <> ProgrammingExercise AND r2.successful = TRUE))
                ), r.completionDate))
            """)
    Set<StudentParticipation> findByStudentIdAndTeamExercisesWithLatestSubmissionsLatestResult(@Param("studentId") long studentId,
            @Param("exercises") Collection<Exercise> exercises);

    /**
     * Team counterpart of {@link #findIndividualRowsForCourseOverview(long, Collection, boolean)}.
     *
     * @param studentId   the requesting user
     * @param exerciseIds the visible team exercises
     * @return flat rows grouped by the overview service
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.ParticipationOverviewRowDTO(
                participation.exercise.id,
                participation.id,
                TYPE(participation),
                participation.initializationState,
                participation.initializationDate,
                participation.testRun,
                participation.individualDueDate,
                participation.presentationScore,
                TREAT(participation AS ProgrammingExerciseStudentParticipation).repositoryUri,
                submission.id,
                submission.submissionDate,
                submission.submitted,
                submission.type,
                programmingSubmission.buildFailed,
                result.id,
                result.completionDate,
                result.score,
                result.rated,
                result.successful,
                result.assessmentType,
                result.codeIssueCount,
                result.testCaseCount,
                result.passedTestCaseCount)
            FROM StudentParticipation participation
                JOIN participation.team.students student
                LEFT JOIN participation.submissions submission
                LEFT JOIN ProgrammingSubmission programmingSubmission ON programmingSubmission.id = submission.id
                LEFT JOIN submission.results result ON (programmingSubmission.id IS NULL OR result.assessmentType IS NULL
                    OR result.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
            WHERE student.id = :studentId
                AND participation.exercise.id IN :exerciseIds
                AND (submission.submissionDate IS NULL OR submission.submissionDate = (
                    SELECT MAX(innerSubmission.submissionDate)
                    FROM Submission innerSubmission
                    WHERE innerSubmission.participation = participation
                ) OR (TYPE(participation.exercise) = ProgrammingExercise
                    AND EXISTS (
                        SELECT automaticResult.id
                        FROM Result automaticResult
                        WHERE automaticResult.submission = submission
                            AND (automaticResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR automaticResult.completionDate IS NOT NULL)
                            AND automaticResult.rated = TRUE
                            AND automaticResult.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                    )
                    AND NOT EXISTS (
                        SELECT newerSubmission.id
                        FROM Submission newerSubmission
                            JOIN newerSubmission.results newerAutomaticResult
                        WHERE newerSubmission.participation = participation
                            AND (newerAutomaticResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR newerAutomaticResult.completionDate IS NOT NULL)
                            AND newerAutomaticResult.rated = TRUE
                            AND newerAutomaticResult.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                            AND (newerSubmission.submissionDate > submission.submissionDate
                                OR newerSubmission.submissionDate = submission.submissionDate AND newerSubmission.id > submission.id)
                    )
                ))
                AND (result.id IS NULL
                    OR result.id = (
                        SELECT MAX(latestResult.id)
                        FROM Result latestResult
                        WHERE latestResult.submission = submission
                            AND (programmingSubmission.id IS NULL OR latestResult.assessmentType IS NULL
                                OR latestResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
                    )
                    OR result.id = (
                        SELECT MAX(latestRatedResult.id)
                        FROM Result latestRatedResult
                        WHERE latestRatedResult.submission = submission
                            AND (latestRatedResult.assessmentType IS NULL OR latestRatedResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR latestRatedResult.completionDate IS NOT NULL)
                            AND latestRatedResult.rated = TRUE
                            AND (latestRatedResult.assessmentType IS NULL
                                OR latestRatedResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                                OR (programmingSubmission.id IS NULL AND latestRatedResult.successful = TRUE))
                    )
                    OR result.id = (
                        SELECT MAX(latestAutomaticResult.id)
                        FROM Result latestAutomaticResult
                        WHERE latestAutomaticResult.submission = submission
                            AND (latestAutomaticResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR latestAutomaticResult.completionDate IS NOT NULL)
                            AND latestAutomaticResult.rated = TRUE
                            AND (latestAutomaticResult.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                                OR (programmingSubmission.id IS NULL AND latestAutomaticResult.successful = TRUE))
                            AND latestAutomaticResult.assessmentType IN (
                                de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC,
                                de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
                    ))
            """)
    List<ParticipationOverviewRowDTO> findTeamRowsForCourseOverview(@Param("studentId") long studentId, @Param("exerciseIds") Collection<Long> exerciseIds);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.team t
            WHERE p.exercise.course.id = :courseId
                AND t.shortName = :teamShortName
            """)
    List<StudentParticipation> findAllByCourseIdAndTeamShortNameWithEagerSubmissionsResult(@Param("courseId") long courseId, @Param("teamShortName") String teamShortName);

    /**
     * Count the number of submissions for each participation for a given team in a course
     *
     * @param courseId      the id of the course for which to consider participations
     * @param teamShortName the short name of the team for which to consider participations
     * @return Tuples of participation ids and number of submissions per participation
     */
    @Query("""
            SELECT p.id, COUNT(s)
            FROM StudentParticipation p
                LEFT JOIN p.submissions s
            WHERE p.team.shortName = :teamShortName
                AND p.exercise.course.id = :courseId
            GROUP BY p.id
            """)
    List<long[]> countSubmissionsPerParticipationByCourseIdAndTeamShortName(@Param("courseId") long courseId, @Param("teamShortName") String teamShortName);

    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND s.id = (SELECT MAX(s1.id) FROM p.submissions s1)
                AND EXISTS (
                    SELECT s1
                    FROM p.submissions s1
                    WHERE s1.participation.id = p.id
                        AND s1.submitted = TRUE
                        AND (r.assessor = :assessor
                            OR r.assessor.id IS NULL)
                )
            """)
    List<StudentParticipation> findAllByParticipationExerciseIdAndResultAssessorAndCorrectionRoundIgnoreTestRuns(@Param("exerciseId") long exerciseId,
            @Param("assessor") User assessor);

    @NonNull
    default StudentParticipation findByIdWithResultsElseThrow(long participationId) {
        return getValueElseThrow(findWithEagerResultsById(participationId), participationId);
    }

    /**
     * Updates the initialization state of a single participation without loading it first.
     * <p>
     * Prefer this over {@code save} on a detached participation whose only change is its state: Spring Data routes a
     * detached entity through {@code merge}, which reads the row back before writing it, so the save costs a SELECT and
     * an UPDATE where one UPDATE does.
     *
     * @param participationId the id of the participation to update
     * @param state           the new initialization state
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentParticipation p
            SET p.initializationState = :state
            WHERE p.id = :participationId
            """)
    void updateInitializationState(@Param("participationId") long participationId, @Param("state") InitializationState state);

    /**
     * Updates the initialization state and the initialization date of a single participation without loading it first.
     *
     * @param participationId    the id of the participation to update
     * @param state              the new initialization state
     * @param initializationDate the new initialization date
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE StudentParticipation p
            SET p.initializationState = :state,
                p.initializationDate = :initializationDate
            WHERE p.id = :participationId
            """)
    void updateInitializationStateAndDate(@Param("participationId") long participationId, @Param("state") InitializationState state,
            @Param("initializationDate") ZonedDateTime initializationDate);

    @NonNull
    default StudentParticipation findByIdWithLatestSubmissionsResultsFeedbackElseThrow(long participationId) {
        return getValueElseThrow(findWithEagerSubmissionsResultsFeedbacksById(participationId), participationId);
    }

    @NonNull
    default StudentParticipation findByIdWithSubmissionsElseThrow(long participationId) {
        return getValueElseThrow(findWithEagerSubmissionsById(participationId), participationId);
    }

    @NonNull
    default StudentParticipation findByIdWithEagerTeamStudentsElseThrow(long participationId) {
        return getValueElseThrow(findByIdWithEagerTeamStudents(participationId), participationId);
    }

    /**
     * Get all participations for the given studentExam and exercises combined with their latest submissions with result.
     * Distinguishes between real exams, practice exams and test runs and only loads the respective participations
     *
     * @param studentExam  studentExam with exercises loaded
     * @param withAssessor (only for non-test runs) if assessor should be loaded with the result
     * @return student's participations with submissions and results
     */
    default List<StudentParticipation> findByStudentExamWithEagerLatestSubmissionResult(StudentExam studentExam, boolean withAssessor) {
        if (studentExam.isTestRun()) {
            return findTestRunParticipationsByStudentIdAndIndividualExercisesWithEagerSubmissionsResult(studentExam.getUser().getId(), studentExam.getExercises());
        }

        if (!studentExam.getExamMode().isReal()) {
            if (withAssessor) {
                return findPracticeExamParticipationsByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultAndAssessorIgnoreTestRuns(studentExam.getId());
            }
            else {
                return findPracticeExamParticipationsByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(studentExam.getId());
            }
        }
        else {
            if (withAssessor) {
                return findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultAndAssessorIgnoreTestRuns(studentExam.getUser().getId(), studentExam.getExercises());
            }
            else {
                return findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(studentExam.getUser().getId(), studentExam.getExercises());
            }
        }
    }

    /**
     * Get all participations for the given studentExam and exercises (not necessarily all exercise of the student exam)
     * Combines the participations with their submissions, but without results and assessors.
     * Distinguishes between student exams and test runs and only loads the respective participations
     *
     * @param studentExam studentExam with exercises loaded
     * @param exercises   exercises for which participations should be loaded
     * @return student's participations with submissions and results
     */
    default List<StudentParticipation> findByStudentExamWithEagerSubmissions(StudentExam studentExam, List<Exercise> exercises) {
        if (studentExam.isTestRun()) {
            return findTestRunParticipationsByStudentIdAndIndividualExercisesWithEagerSubmissions(studentExam.getUser().getId(), exercises);
        }
        else {
            return findByStudentIdAndIndividualExercisesWithEagerSubmissionsIgnoreTestRuns(studentExam.getUser().getId(), exercises);
        }
    }

    /**
     * Get all participations for all exercises of the given studentExam combined with their submissions, but without results and assessors.
     * Distinguishes between student exams and test runs and only loads the respective participations
     *
     * @param studentExam studentExam with exercises loaded
     * @return student's participations with submissions and results
     */
    default List<StudentParticipation> findByStudentExamWithEagerSubmissions(StudentExam studentExam) {
        return findByStudentExamWithEagerSubmissions(studentExam, studentExam.getExercises());
    }

    /**
     * Get a mapping of participation ids to the number of submission for each participation.
     *
     * @param courseId      the id of the course for which to consider participations
     * @param teamShortName the short name of the team for which to consider participations
     * @return a map of submissions per participation in the given course for the team
     */
    default Map<Long, Integer> countSubmissionsPerParticipationByCourseIdAndTeamShortNameAsMap(long courseId, String teamShortName) {
        return convertListOfCountsIntoMap(countSubmissionsPerParticipationByCourseIdAndTeamShortName(courseId, teamShortName));
    }

    @Query("""
            SELECT COUNT(p)
            FROM StudentParticipation p
                LEFT JOIN p.exercise exercise
            WHERE exercise.id = :exerciseId
                AND p.testRun = :testRun
            GROUP BY exercise.id
            """)
    Long countParticipationsByExerciseIdAndTestRun(@Param("exerciseId") long exerciseId, @Param("testRun") boolean testRun);

    record ExamParticipationCount(long exerciseId, boolean testRun, long count) {
    }

    /**
     * Keep graded participations separate from the test runs that restrict quiz editing.
     *
     * @param exerciseIds the exercises of this exam
     * @return counts by exercise and test-run flag for the groups with at least one participation
     */
    @Query("""
            SELECT p.exercise.id, p.testRun, COUNT(p)
            FROM StudentParticipation p
            WHERE p.exercise.id IN :exerciseIds AND p.testRun IS NOT NULL
            GROUP BY p.exercise.id, p.testRun
            """)
    List<ExamParticipationCount> countExamParticipations(Set<Long> exerciseIds);

    /**
     * Gets all the participations of the user in the given exercises
     *
     * @param user            the user to get the participations for
     * @param exercises       the exercise to get the participations for
     * @param includeTestRuns flag that indicates whether test run participations should be included
     * @return an unmodifiable list of participations of the user in the exercises
     */
    default Set<StudentParticipation> getAllParticipationsOfUserInExercises(User user, Set<Exercise> exercises, boolean includeTestRuns) {
        Map<ExerciseMode, List<Exercise>> exercisesGroupedByExerciseMode = exercises.stream().collect(Collectors.groupingBy(Exercise::getMode));

        Set<Exercise> individualExercises = exercisesGroupedByExerciseMode.getOrDefault(ExerciseMode.INDIVIDUAL, List.of()).stream().filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Exercise> teamExercises = exercisesGroupedByExerciseMode.getOrDefault(ExerciseMode.TEAM, List.of()).stream().filter(Objects::nonNull).collect(Collectors.toSet());

        // Note: we need two database calls here, because of performance reasons: the entity structure for team is significantly different and a combined database call
        // would lead to a SQL statement that cannot be optimized. However, we only call the database if needed, i.e. if the exercise set is not empty

        // 1st: fetch participations, submissions and results for individual exercises
        Set<StudentParticipation> individualParticipations = individualExercises.isEmpty() ? Set.of()
                : findByStudentIdAndIndividualExercisesWithLatestSubmissionLatestResult(user.getId(), individualExercises, includeTestRuns);

        // 2nd: fetch participations, submissions and results for team exercises
        Set<StudentParticipation> teamParticipations = teamExercises.isEmpty() ? Set.of()
                : findByStudentIdAndTeamExercisesWithLatestSubmissionsLatestResult(user.getId(), teamExercises);

        // 3rd: merge both into one set for further processing
        return Stream.concat(individualParticipations.stream(), teamParticipations.stream()).collect(Collectors.toSet());
    }

    /**
     * Checks if the exercise has any test runs
     *
     * @param exerciseId the exercise for which we check if test runs exist
     * @return whether at least one participation of the exercise is a test run
     */
    default boolean hasTestRuns(long exerciseId) {
        Long testRunParticipations = countParticipationsByExerciseIdAndTestRun(exerciseId, true);
        return testRunParticipations != null && testRunParticipations > 0;
    }

    @Query("""
            SELECT DISTINCT a.submission.participation.id
            FROM SubmittedAnswer a
            WHERE a.submission.participation.exercise.exerciseGroup.exam.id = :examId
            """)
    Set<Long> findParticipationIdsWithQuizAnswersInExam(@Param("examId") long examId);

    /**
     * Gets the sum of all presentation scores for the given course and student.
     *
     * @param courseId  the id of the course
     * @param studentId the id of the student
     * @return the sum of all presentation scores for the given course and student
     */
    @Query("""
            SELECT COALESCE(SUM(p.presentationScore), 0)
            FROM StudentParticipation p
                LEFT JOIN p.team.students ts
            WHERE p.exercise.course.id = :courseId
                AND p.presentationScore IS NOT NULL
                AND (p.student.id = :studentId OR ts.id = :studentId)
            """)
    double sumPresentationScoreByStudentIdAndCourseId(@Param("courseId") long courseId, @Param("studentId") long studentId);

    /**
     * Maps all given studentIds to their presentation score sum for the given course.
     *
     * @param courseId   the id of the course
     * @param studentIds the ids of the students
     * @return a set of id to presentation score sum mappings
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.domain.participation.IdToPresentationScoreSum(
                COALESCE(p.student.id, ts.id),
                COALESCE(SUM(p.presentationScore), 0)
            )
            FROM StudentParticipation p
                LEFT JOIN p.team.students ts
            WHERE p.exercise.course.id = :courseId
                AND p.presentationScore IS NOT NULL
                AND (p.student.id IN :studentIds OR ts.id IN :studentIds)
            GROUP BY COALESCE(p.student.id, ts.id)
            """)
    Set<IdToPresentationScoreSum> sumPresentationScoreByStudentIdsAndCourseId(@Param("courseId") long courseId, @Param("studentIds") Set<Long> studentIds);

    @Query("""
            SELECT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.submissions s
            WHERE p.exercise.id = :exerciseId
            """)
    Set<StudentParticipation> findByExerciseIdWithEagerSubmissions(@Param("exerciseId") long exerciseId);

    /**
     * Maps all given studentIds to their presentation score sum for the given course.
     *
     * @param courseId   the id of the course
     * @param studentIds the ids of the students
     * @return a map of studentId to presentation score sum
     */
    default Map<Long, Double> mapStudentIdToPresentationScoreSumByCourseIdAndStudentIds(long courseId, Set<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return Map.of();
        }
        var studentIdToPresentationScoreSum = sumPresentationScoreByStudentIdsAndCourseId(courseId, studentIds);
        return studentIdToPresentationScoreSum.stream().collect(toMap(IdToPresentationScoreSum::participantId, IdToPresentationScoreSum::presentationScoreSum));
    }

    /**
     * Gets the average presentation score for all participations of the given course.
     *
     * @param courseId the id of the course
     * @return the average presentation score
     */
    @Query("""
            SELECT COALESCE(AVG(p.presentationScore), 0)
            FROM StudentParticipation p
                LEFT JOIN p.team.students ts
            WHERE p.exercise.course.id = :courseId
                AND p.presentationScore IS NOT NULL
            """)
    double getAvgPresentationScoreByCourseId(@Param("courseId") long courseId);

    /**
     * Retrieves aggregated feedback details for a given exercise, including the count of each unique feedback detail text,
     * test case name, task, and error category.
     * <br>
     * The query calculates:
     * - The number of occurrences of each feedback detail (COUNT).
     * - The relative count as a percentage of the total distinct results.
     * - The corresponding task name for each feedback item by checking if the feedback test case name is associated with a task.
     * If a feedback item is not assigned to a task, it is labeled as "Not assigned to task."
     * - The error category for each feedback item, classified as one of "Student Error", "Ares Error", or "AST Error".
     * The category is derived from the start of the message, ignoring case: an English or German Ares security message
     * (also behind the {@code java.lang.SecurityException: } prefix a Gradle test report adds) is an "Ares Error", an English
     * or German Ares AST message is an "AST Error", and every other message is a "Student Error".
     * The German AST message is recognised in three spellings: with a precomposed "ü", with "u" followed by U+0308, and with
     * "w" followed by U+0308, which Ares 2 writes by mistake. Stored results keep that text even once Ares corrects its
     * message bundle.
     * <br>
     * It supports filtering by:
     * - Search term: Case-insensitive filtering on feedback detail text.
     * - Test case names: Filters feedback based on specific test case names (optional).
     * - Task names: Filters feedback based on specific task names by mapping them to their associated test cases.
     * If "Not assigned to task" is specified, only feedback entries without an associated task will be returned.
     * - Occurrence range: Filters feedback where the number of occurrences (COUNT) is between the specified minimum and maximum values (inclusive).
     * - Error categories: Filters feedback based on error categories, which can be "Student Error", "Ares Error", or "AST Error".
     * <br>
     * Grouping is done by feedback detail text, test case name and error category. The occurrence count is filtered using the HAVING clause.
     * <br>
     * The projected detail text follows the legacy preview contract of {@code Feedback#setDetailText}: messages longer than
     * {@code FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH} are cut to {@code FEEDBACK_PREVIEW_TEXT_MAX_LENGTH} (294 characters plus the
     * {@code " [...]"} marker) — the unpaged grouped-analysis path would otherwise hold every distinct full message (up to 20k
     * characters) in memory. Searching and grouping still operate on the full deduplicated message.
     *
     * @param exerciseId            The ID of the exercise for which feedback details should be retrieved.
     * @param searchTerm            The search term used for filtering the feedback detail text (optional).
     * @param filterTestCases       List of active test case names to filter the feedback results (optional).
     * @param filterTaskNames       List of task names to filter feedback results based on the associated test cases (optional).
     *                                  If "Not assigned to task" is specified, only feedback entries without an associated task will be returned.
     * @param minOccurrence         The minimum number of occurrences to include in the results.
     * @param maxOccurrence         The maximum number of occurrences to include in the results.
     * @param filterErrorCategories List of error categories to filter the feedback results. Supported categories include "Student Error",
     *                                  "Ares Error", and "AST Error".
     * @param pageable              Pagination information to apply.
     * @return A page of {@link FeedbackDetailDTO} objects representing the aggregated feedback details.
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.FeedbackDetailDTO(
                LISTAGG(CAST(-(f.id * de.tum.cit.aet.artemis.core.config.Constants.SYNTHETIC_FEEDBACK_ID_STRIDE) AS string), ',') WITHIN GROUP (ORDER BY f.id),
                COUNT(f.id),
                0,
                COALESCE(MIN(CASE
                    WHEN LENGTH(m.text) > de.tum.cit.aet.artemis.core.config.Constants.FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH
                    THEN CONCAT(SUBSTRING(m.text, 1, 294), ' [...]')
                    ELSE m.text
                    END), ''),
                tc.testName,
                COALESCE((
                    SELECT MAX(t.taskName)
                    FROM ProgrammingExerciseTask t
                    LEFT JOIN t.testCases tct
                    WHERE t.exercise.id = :exerciseId AND tct.testName = tc.testName
                ), 'Not assigned to task'),
                CASE
                    WHEN LOWER(MIN(m.text)) LIKE 'ares security error%'
                        OR LOWER(MIN(m.text)) LIKE 'ares sicherheitsfehler%'
                        OR LOWER(MIN(m.text)) LIKE 'ares-sicherheitsfehler%'
                        OR LOWER(MIN(m.text)) LIKE 'java.lang.securityexception: ares security error%'
                        OR LOWER(MIN(m.text)) LIKE 'java.lang.securityexception: ares sicherheitsfehler%'
                        OR LOWER(MIN(m.text)) LIKE 'java.lang.securityexception: ares-sicherheitsfehler%' THEN 'Ares Error'
                    WHEN LOWER(MIN(m.text)) LIKE 'unwanted statement found%'
                        OR LOWER(MIN(m.text)) LIKE 'unerwünschte anweisung gefunden%'
                        OR LOWER(MIN(m.text)) LIKE 'unerwu\u0308nschte anweisung gefunden%'
                        OR LOWER(MIN(m.text)) LIKE 'unerw\u0308nschte anweisung gefunden%' THEN 'AST Error'
                    ELSE 'Student Error'
                END,
                CASE WHEN MAX(LENGTH(m.text)) > de.tum.cit.aet.artemis.core.config.Constants.FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH THEN TRUE ELSE FALSE END
            )
            FROM ProgrammingExerciseStudentParticipation p
                INNER JOIN p.submissions s
                INNER JOIN s.results r ON r.id = (
                    SELECT MAX(r2.id)
                    FROM Submission s2 JOIN s2.results r2
                    WHERE s2.participation = p
            )
                INNER JOIN r.testCaseFeedbacks f
                INNER JOIN f.testCase tc
                LEFT JOIN f.message m
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND f.positive = FALSE
                AND (:searchTerm = '' OR LOWER(m.text) LIKE LOWER(CONCAT('%', REPLACE(REPLACE(:searchTerm, '%', '\\%'), '_', '\\_'), '%')) ESCAPE '\\')
                AND (:#{#filterTestCases != NULL && #filterTestCases.size() < 1} = TRUE OR tc.testName IN (:filterTestCases))
                AND (:#{#filterTaskNames != NULL && #filterTaskNames.size() < 1} = TRUE OR tc.testName NOT IN (
                        SELECT tct.testName
                        FROM ProgrammingExerciseTask t
                        LEFT JOIN t.testCases tct
                        WHERE t.taskName IN (:filterTaskNames)
                    ))
                AND (:#{#filterErrorCategories != NULL && #filterErrorCategories.size() < 1} = TRUE OR CASE
                            WHEN LOWER(m.text) LIKE 'ares security error%'
                                OR LOWER(m.text) LIKE 'ares sicherheitsfehler%'
                                OR LOWER(m.text) LIKE 'ares-sicherheitsfehler%'
                                OR LOWER(m.text) LIKE 'java.lang.securityexception: ares security error%'
                                OR LOWER(m.text) LIKE 'java.lang.securityexception: ares sicherheitsfehler%'
                                OR LOWER(m.text) LIKE 'java.lang.securityexception: ares-sicherheitsfehler%' THEN 'Ares Error'
                            WHEN LOWER(m.text) LIKE 'unwanted statement found%'
                                OR LOWER(m.text) LIKE 'unerwünschte anweisung gefunden%'
                                OR LOWER(m.text) LIKE 'unerwu\u0308nschte anweisung gefunden%'
                                OR LOWER(m.text) LIKE 'unerw\u0308nschte anweisung gefunden%' THEN 'AST Error'
                            ELSE 'Student Error'
                        END IN (:filterErrorCategories))
            GROUP BY m.id, tc.testName
            HAVING COUNT(f.id) BETWEEN :minOccurrence AND :maxOccurrence
            """)
    Page<FeedbackDetailDTO> findFilteredFeedbackByExerciseId(@Param("exerciseId") long exerciseId, @Param("searchTerm") String searchTerm,
            @Param("filterTestCases") List<String> filterTestCases, @Param("filterTaskNames") List<String> filterTaskNames, @Param("minOccurrence") long minOccurrence,
            @Param("maxOccurrence") long maxOccurrence, @Param("filterErrorCategories") List<String> filterErrorCategories, @Param("pageable") Pageable pageable);

    /**
     * Counts the distinct number of latest results for a given exercise, excluding those in practice mode.
     * <br>
     * For each participation, it selects only the latest result (using MAX) and ensures that the participation is not a test run.
     *
     * @param exerciseId Exercise ID for which distinct results should be counted.
     * @return The total number of distinct latest results for the given exercise.
     */
    @Query("""
            SELECT COUNT(DISTINCT r.id)
            FROM ProgrammingExerciseStudentParticipation p
                INNER JOIN p.submissions s
                INNER JOIN s.results r ON r.id = (
                         SELECT MAX(r2.id)
                         FROM Submission s2 JOIN s2.results r2
                         WHERE s2.participation = p
                     )
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
            """)
    long countDistinctResultsByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Retrieves the maximum feedback count for a given exercise.
     * <br>
     * This query calculates the maximum number of feedback occurrences across all feedback entries for a specific exercise.
     * It considers only the latest result per participation and excludes test runs.
     * <br>
     * Grouping is done by feedback detail text and test case name, and the maximum feedback count is returned.
     *
     * @param exerciseId The ID of the exercise for which the maximum feedback count is to be retrieved.
     * @return The maximum count of feedback occurrences for the given exercise, 0 if there is no negative feedback.
     */
    // TODO: move this query to a more appropriate repository, either feedbackRepository or exerciseRepository
    @Query("""
            SELECT COALESCE(MAX(feedbackCounts.feedbackCount), 0)
            FROM (
                SELECT COUNT(f.id) AS feedbackCount
                FROM ProgrammingExerciseStudentParticipation p
                INNER JOIN p.submissions s
                INNER JOIN s.results r ON r.id = (
                    SELECT MAX(sr.id)
                    FROM p.submissions ps
                    INNER JOIN ps.results sr
                    WHERE ps.participation.id = p.id
                )
                INNER JOIN r.testCaseFeedbacks f
                LEFT JOIN f.message m
                WHERE p.exercise.id = :exerciseId
                    AND p.testRun = FALSE
                    AND f.positive = FALSE
                GROUP BY m.id, f.testCase.id
            ) AS feedbackCounts
            """)
    long findMaxCountForExercise(@Param("exerciseId") long exerciseId);

    /**
     * Retrieves a paginated list of students affected by specific feedback entries for a given programming exercise.
     * <br>
     *
     * @param exerciseId for which the affected student participation data is requested.
     * @param resultIds  used to filter the participation to only those whose latest result is affected by the feedback.
     * @return A list of {@link FeedbackAffectedStudentDTO} objects, each representing a student affected by the feedback.
     */
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.assessment.dto.FeedbackAffectedStudentDTO(
                                p.id,
                                p.student.firstName,
                                p.student.lastName,
                                p.student.login,
                                p.repositoryUri
                            )
            FROM ProgrammingExerciseStudentParticipation p
                INNER JOIN p.submissions s
                INNER JOIN s.results r ON r.id = (
                    SELECT MAX(r2.id)
                    FROM Submission s2 JOIN s2.results r2
                    WHERE s2.participation = p
            )
            WHERE p.exercise.id = :exerciseId
                AND r.id IN :resultIds
                AND p.testRun = FALSE
            ORDER BY p.student.firstName ASC
            """)
    List<FeedbackAffectedStudentDTO> findAffectedStudentsByResultIds(@Param("exerciseId") long exerciseId, @Param("resultIds") List<Long> resultIds);

    /**
     * Retrieves the logins of students affected by a specific feedback detail text in a given exercise.
     * <p>
     * The given detail texts come from {@link #findFilteredFeedbackByExerciseId} and therefore carry the legacy
     * preview contract of {@code Feedback#setDetailText} (messages longer than
     * {@code FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH} are cut to 294 characters plus the {@code " [...]"} marker).
     * The comparison has to apply the very same projection to the stored message, otherwise no student would be
     * matched for any long feedback.
     *
     * @param exerciseId   The ID of the exercise for which affected students are requested.
     * @param detailTexts  The feedback detail text to filter by.
     * @param testCaseName The name of the test case for which the feedback is given.
     * @return A list of student logins affected by the given feedback detail text in the specified exercise.
     */
    @Query("""
            SELECT DISTINCT p.student.login
            FROM ProgrammingExerciseStudentParticipation p
                INNER JOIN p.submissions s
                INNER JOIN s.results r ON r.id = (
                    SELECT MAX(r2.id)
                    FROM Submission s2 JOIN s2.results r2
                    WHERE s2.participation = p
            )
                INNER JOIN r.testCaseFeedbacks f
                INNER JOIN f.testCase tc
                LEFT JOIN f.message m
            WHERE p.exercise.id = :exerciseId
                AND COALESCE(CASE
                    WHEN LENGTH(m.text) > de.tum.cit.aet.artemis.core.config.Constants.FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH
                    THEN CONCAT(SUBSTRING(m.text, 1, 294), ' [...]')
                    ELSE m.text
                    END, '') IN :detailTexts
                AND tc.testName = :testCaseName
                AND p.testRun = FALSE
            """)
    List<String> findAffectedLoginsByFeedbackDetailText(@Param("exerciseId") long exerciseId, @Param("detailTexts") List<String> detailTexts,
            @Param("testCaseName") String testCaseName);

    record FeatureBonusSum(long studentId, double points) {
    }

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository$FeatureBonusSum(
                awards.studentId, SUM(awards.points))
            FROM (
                SELECT COALESCE(student.id, teamStudent.id) AS studentId, LEAST(SUM(feedback.featureBonusPoints), ex.featureBonusPoints) AS points
                FROM StudentParticipation p
                    JOIN TREAT(p.exercise AS ProgrammingExercise) ex
                    LEFT JOIN p.student student
                    LEFT JOIN p.team team
                    LEFT JOIN team.students teamStudent
                    JOIN p.submissions submission
                    JOIN submission.results result
                    JOIN result.feedbacks feedback
                WHERE ex.course.id = :courseId
                    AND ex.featureBonusPoints > 0
                    AND p.testRun = FALSE
                    AND feedback.featureBonusPoints IS NOT NULL
                    AND COALESCE(student.id, teamStudent.id) IS NOT NULL
                    AND result.id = (
                        SELECT assessment.id
                        FROM Submission candidate JOIN candidate.results assessment
                        WHERE candidate.participation = p
                            AND assessment.rated = TRUE
                            AND assessment.completionDate IS NOT NULL
                            AND assessment.assessor IS NOT NULL
                            AND COALESCE(assessment.exampleResult, FALSE) = FALSE
                        ORDER BY assessment.completionDate DESC, assessment.id DESC
                        LIMIT 1
                    )
                GROUP BY p.id, COALESCE(student.id, teamStudent.id), ex.featureBonusPoints
            ) awards
            GROUP BY awards.studentId
            """)
    List<FeatureBonusSum> findFeatureBonusSumsByCourseId(@Param("courseId") long courseId);

    /**
     * Finds all grade scores for all exercises in a course, including individual and team exercises.
     * Need special handling for quiz exercises, as the submission date is stored in reverse order compared to all other exercise types.
     *
     * @param courseId the id of the course for which to find all grade scores
     * @return a set of {@link CourseGradeScoreDTO}
     */
    default Set<CourseGradeScoreDTO> findGradeScoresForAllExercisesForCourse(long courseId) {
        // Distinguish between individual and team participations for performance reasons
        Set<CourseGradeScoreDTO> individualGradeScores = findIndividualGradesByCourseId(courseId);
        Set<CourseGradeScoreDTO> individualQuizGradeScores = findIndividualQuizGradesByCourseId(courseId);
        Set<CourseGradeScoreDTO> teamGradeScores = findTeamGradesByCourseId(courseId);
        return Stream.of(individualGradeScores, individualQuizGradeScores, teamGradeScores).flatMap(Collection::stream).collect(Collectors.toSet());
    }

    /**
     * Restrict the three course score queries to students whose bonus is being calculated.
     *
     * @param courseId   course providing the bonus
     * @param studentIds students included in the calculation
     * @return individual and team grades of the requested students
     */
    default Set<CourseGradeScoreDTO> findCourseGradeScoresForStudents(long courseId, Collection<Long> studentIds) {
        return Stream.of(findIndividualGradesByCourseId(courseId, false, studentIds), findIndividualQuizGradesByCourseId(courseId, false, studentIds),
                findTeamGradesByCourseId(courseId, false, studentIds)).flatMap(Collection::stream).collect(Collectors.toSet());
    }

    /**
     * Finds all grade scores for all exercises in one course, including individual and team exercises, for one specific user
     * Need special handling for quiz exercises, as the submission date is stored in reverse order compared to all other exercise types.
     *
     * @param courseId  the id of the course for which to find all grade scores
     * @param studentId the id of the student for which to find all grade scores
     * @return a list of {@link CourseGradeScoreDTO}
     */
    default List<CourseGradeScoreDTO> findGradeScoresForAllExercisesForCourseAndStudent(long courseId, long studentId) {
        // Distinguish between individual and team participations for performance reasons
        Set<CourseGradeScoreDTO> individualGradeScores = findIndividualGradesByCourseIdAndStudentId(Set.of(courseId), studentId);
        Set<CourseGradeScoreDTO> individualQuizGradeScores = findIndividualQuizGradesByCourseIdAndStudentId(Set.of(courseId), studentId);
        Set<CourseGradeScoreDTO> teamGradeScores = findTeamGradesByCourseIdAndStudentId(Set.of(courseId), studentId);
        return Stream.of(individualGradeScores, individualQuizGradeScores, teamGradeScores).flatMap(Collection::stream).toList();
    }

    /**
     * Count the number of presentation scores for a participant (regular or team exercise) in a course.
     * This query handles both individual participations and team participations where the participant is a team member.
     *
     * @param courseId                the id of the course
     * @param participantId           the id of the participant (student for individual exercises, can be student for team exercises)
     * @param excludedParticipationId optional participation id to exclude from the count (e.g., when updating an existing participation)
     * @return the count of presentation scores for the participant in the course
     */
    @Query("""
            SELECT COUNT(p)
            FROM StudentParticipation p
                LEFT JOIN p.team.students ts
            WHERE p.exercise.course.id = :courseId
                AND p.presentationScore IS NOT NULL
                AND (p.student.id = :participantId OR ts.id = :participantId)
                AND (p.id <> :excludedParticipationId)
            """)
    long countPresentationScoresForParticipant(@Param("courseId") long courseId, @Param("participantId") long participantId,
            @Param("excludedParticipationId") long excludedParticipationId);

    // Explicit Character.isWhitespace ranges keep String.isBlank semantics on both PostgreSQL and MySQL,
    // where the built-in whitespace classes disagree (for example on non-breaking space).
    String NON_BLANK = "[^\t\n\013\f\r\034-\040\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]";

    /**
     * Reads the highest-id submission and its highest-id result per participation, as used for the displayed score,
     * submission status and correction rounds. Apply the rated filter after selecting the result so an unrated latest
     * result cannot expose an older score. The date-based query for awarded points has separate semantics.
     *
     * @param studentIds  students with a real exam
     * @param exerciseIds exercises assigned in the exam
     * @return submission details without the student, exercise, submission or result entities
     */
    default List<ExamSubmissionScoreDTO> findLatestExamSubmissionScores(Collection<Long> studentIds, Collection<Long> exerciseIds) {
        return findLatestExamSubmissionScores(studentIds, exerciseIds, NON_BLANK);
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExamSubmissionScoreDTO(
                p.student.id, p.exercise.id, p.id, s.id,
                CASE WHEN r.completionDate IS NOT NULL AND (r.assessmentType IS NULL
                    OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                    OR (TYPE(s) <> ProgrammingSubmission AND r.successful = TRUE)) THEN r.score ELSE NULL END,
                s.type, REGEXP_LIKE(s.text, :nonBlank) IS TRUE, COALESCE(LENGTH(s.filePath), 0) > 0,
                CASE WHEN REGEXP_LIKE(s.explanationText, :nonBlank) THEN NULL ELSE s.model END,
                REGEXP_LIKE(s.explanationText, :nonBlank) IS TRUE)
            FROM StudentParticipation p
                JOIN p.submissions s
                JOIN s.results r
            WHERE p.testRun = FALSE
                AND p.student.id IN :studentIds
                AND p.exercise.id IN :exerciseIds
                AND s.id = (SELECT MAX(s2.id) FROM p.submissions s2)
                AND r.id = (SELECT MAX(r2.id) FROM s.results r2)
                AND r.rated = TRUE
            """)
    List<ExamSubmissionScoreDTO> findLatestExamSubmissionScores(Collection<Long> studentIds, Collection<Long> exerciseIds, String nonBlank);

    /**
     * Keep attempts separate even when the student practises the same exercise repeatedly.
     * Match Submission.getLatestCompletedResult, including ties and failed or pending Athena requests.
     *
     * @param attemptIds practice exam attempts included in this score calculation
     * @return one row per participation, including those still missing a submission
     */
    default List<PracticeExamSubmissionDTO> findPracticeExamSubmissionScores(Collection<Long> attemptIds) {
        return findPracticeExamSubmissionScores(attemptIds, true, NON_BLANK);
    }

    @Query("""
            SELECT se.id, p.id, p.exercise.id, s.id, s.type,
                   (:withContent = TRUE AND REGEXP_LIKE(s.text, :nonBlank) IS TRUE), COALESCE(LENGTH(s.filePath), 0) > 0,
                   CASE WHEN :withContent = FALSE OR REGEXP_LIKE(s.explanationText, :nonBlank) THEN NULL ELSE s.model END,
                   (:withContent = TRUE AND REGEXP_LIKE(s.explanationText, :nonBlank) IS TRUE),
                   s.submissionDate IS NOT NULL, s.submitted IS TRUE, s.buildFailed IS TRUE,
                   r.id IS NOT NULL, r.rated IS TRUE, r.score
            FROM StudentExam se
                JOIN se.studentParticipations p
                LEFT JOIN p.submissions s ON s.id = (SELECT MAX(s2.id) FROM p.submissions s2)
                LEFT JOIN s.results r ON r.id = (
                    SELECT r2.id FROM s.results r2
                    WHERE r2.completionDate IS NOT NULL
                        AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            OR (TYPE(s) <> ProgrammingSubmission AND r2.successful = TRUE))
                    ORDER BY r2.completionDate DESC, r2.id DESC LIMIT 1)
            WHERE se.id IN :attemptIds
                AND p.testRun = FALSE
            """)
    List<PracticeExamSubmissionDTO> findPracticeExamSubmissionScores(Collection<Long> attemptIds, boolean withContent, String nonBlank);

    /**
     * Load participations by their IDs with the latest submission (individual mode).
     * Used as the data-loading step after the paginated ID query.
     *
     * @param ids the participation IDs to load
     * @return participations with student and latest submission eagerly fetched
     */
    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.student
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
            WHERE p.id IN :ids
                AND (s.id IS NULL
                    OR s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation = p
                    ))
            """)
    List<StudentParticipation> findByIdsWithLatestSubmission(@Param("ids") Collection<Long> ids);

    /**
     * Load participations by their IDs with the latest submission (team mode).
     * Used as the data-loading step after the paginated ID query.
     *
     * @param ids the participation IDs to load
     * @return participations with team, team students, student, and latest submission eagerly fetched; the student is the one of a practice participation, which has no team
     */
    @Query("""
            SELECT DISTINCT p
            FROM StudentParticipation p
                LEFT JOIN FETCH p.student
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
            WHERE p.id IN :ids
                AND (s.id IS NULL
                    OR s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation = p
                    ))
            """)
    List<StudentParticipation> findByIdsWithLatestSubmissionWithTeamInformation(@Param("ids") Collection<Long> ids);

    /**
     * Count the number of submissions for each participation identified by the given IDs.
     *
     * @param ids the participation IDs to count submissions for
     * @return tuples of participation id and submission count
     */
    @Query("""
            SELECT p.id, COUNT(s)
            FROM StudentParticipation p
                LEFT JOIN p.submissions s
            WHERE p.id IN :ids
            GROUP BY p.id
            """)
    List<long[]> countSubmissionsPerParticipationByIds(@Param("ids") Collection<Long> ids);

    /**
     * Get a mapping of participation ids to the number of submissions for the given participation IDs.
     *
     * @param ids the participation IDs
     * @return a map of participation id to submission count
     */
    default Map<Long, Integer> countSubmissionsPerParticipationByIdsAsMap(Collection<Long> ids) {
        return convertListOfCountsIntoMap(countSubmissionsPerParticipationByIds(ids));
    }

    record ManagementId(Long id) {
    }

    /**
     * Returns participation IDs for the management page using validated filters and the requested search and ordering.
     *
     * @param exerciseId       exercise to search
     * @param teamMode         whether team and practice participations should be included
     * @param search           search and ordering
     * @param filters          validated selections
     * @param scoreRangeLower  inclusive lower score bound, or null
     * @param scoreRangeUpper  upper score bound, or null
     * @param stuckBuildCutoff cutoff for builds without results
     * @param pageable         pagination information
     * @return a page of matching participation IDs
     */
    default Page<Long> findParticipationIdsForManagement(long exerciseId, boolean teamMode, PagedSearchDTO search, Set<ParticipationFilter> filters,
            @Nullable Integer scoreRangeLower, @Nullable Integer scoreRangeUpper, ZonedDateTime stuckBuildCutoff, Pageable pageable) {
        Specification<StudentParticipation> spec = Specification.where(StudentParticipationSpecs.forExercise(exerciseId)).and(StudentParticipationSpecs.forManagementMode(teamMode))
                .and(StudentParticipationSpecs.searchForManagement(search.searchTerm(), teamMode))
                .and(StudentParticipationSpecs.managementFilters(filters, stuckBuildCutoff, scoreRangeLower, scoreRangeUpper)).and(StudentParticipationSpecs
                        .orderedForManagement(search.sortedColumn(), search.sortingOrder() != null ? search.sortingOrder() : SortingOrder.ASCENDING, teamMode));
        Pageable unsortedPageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.unsorted());
        return findBy(spec, query -> query.as(ManagementId.class).page(unsortedPageable)).map(ManagementId::id);
    }

    /**
     * Checks whether preparation has created any participation for an exercise assigned in this exam, including failed
     * initialization. Test runs do not establish preparation intent for the registered cohort.
     *
     * @param examId the exam whose preparation may have started
     * @return whether a registered-cohort participation exists
     */
    @Query("""
            SELECT COUNT(p) > 0
            FROM StudentParticipation p
                JOIN StudentExam se ON p.student.id = se.user.id
                JOIN se.exercises e
            WHERE se.exam.id = :examId
                AND e.exerciseGroup.exam.id = :examId
                AND e.id = p.exercise.id
                AND p.testRun = FALSE
            """)
    boolean existsParticipationByExamIdIgnoreTestRuns(@Param("examId") long examId);

    /**
     * Counts each student once per assigned exercise variant, even after re-registration.
     *
     * @param examId the exam whose assignments to check
     * @return the number of initialized or finished student-exercise pairs
     */
    @Query("""
            SELECT COUNT(DISTINCT (p.exercise.id, p.student.id))
            FROM StudentParticipation p
                JOIN StudentExam se ON p.student.id = se.user.id
                JOIN se.exercises e
            WHERE se.exam.id = :examId
                AND e.exerciseGroup.exam.id = :examId
                AND e.id = p.exercise.id
                AND p.testRun = FALSE
                AND (p.initializationState = de.tum.cit.aet.artemis.exercise.domain.InitializationState.INITIALIZED
                    OR p.initializationState = de.tum.cit.aet.artemis.exercise.domain.InitializationState.FINISHED)
            """)
    long countInitializedParticipationsForExamIgnoreTestRuns(@Param("examId") long examId);

    @Query("""
            SELECT p.exercise.id, p.id
            FROM StudentParticipation p
            WHERE p.exercise.id IN :exerciseIds
            """)
    List<ExerciseAttemptIdDTO> findIdsForExamReset(List<Long> exerciseIds);

    // Only plain participations with no dependent records can bypass the normal per-participation cleanup.
    // Programming repositories, uploaded files, quiz answers and assessment/progress work stay on that path.
    @Query("""
            SELECT p.id
            FROM StudentParticipation p
            WHERE p.id IN :ids AND TYPE(p) = StudentParticipation
                AND NOT EXISTS (
                    SELECT s.id FROM Submission s
                    WHERE s.participation = p AND (
                        TYPE(s) NOT IN (TextSubmission, ModelingSubmission)
                        OR s.results IS NOT EMPTY OR s.versions IS NOT EMPTY
                        OR EXISTS (SELECT b.id FROM TextBlock b WHERE b.submission.id = s.id)
                    )
                )
            """)
    Set<Long> findSimpleExamParticipationIds(List<Long> ids);

    @Modifying
    @Query("""
            DELETE FROM Submission s
            WHERE s.participation.id IN :ids AND TYPE(s) IN (TextSubmission, ModelingSubmission)
                AND s.results IS EMPTY AND s.versions IS EMPTY
                AND NOT EXISTS (SELECT b.id FROM TextBlock b WHERE b.submission.id = s.id)
            """)
    void deleteSimpleExamSubmissions(Set<Long> ids);

    @Modifying
    @Query("""
            DELETE FROM StudentParticipation p
            WHERE p.id IN :ids AND TYPE(p) = StudentParticipation AND p.submissions IS EMPTY
            """)
    int deleteEmptyExamParticipations(Set<Long> ids);

    /**
     * Remove only the submission types without files or other external data and their parents in one transaction.
     * Recheck dependents at deletion so a concurrent assessment cannot be silently discarded.
     *
     * @param ids plain participation IDs selected during exam cleanup
     * @return the number of participations removed, excluding those that now need full cleanup
     */
    @Transactional
    default int deleteSimpleExamParticipations(Set<Long> ids) {
        deleteSimpleExamSubmissions(ids);
        return deleteEmptyExamParticipations(ids);
    }

    // Match each student's own assigned exercises. A single practice attempt can have work saved
    // before preparation recorded the attempt link. Retakes must use that link instead.
    @Query("""
            SELECT DISTINCT p
            FROM StudentExam se
                JOIN se.exercises assigned
                JOIN StudentParticipation p ON p.student = se.user AND p.exercise = assigned
                JOIN FETCH p.student
                JOIN FETCH p.exercise e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam exam
                LEFT JOIN FETCH exam.course
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
            WHERE se.id IN :studentExamIds AND p.testRun = FALSE AND TYPE(assigned) <> QuizExercise
                AND (s.id IS NULL OR s.id = (SELECT MAX(s2.id) FROM p.submissions s2))
            """)
    List<StudentParticipation> findSingleAttemptParticipationsForAssessment(List<Long> studentExamIds);

    @Modifying
    @Transactional
    @Query("""
            UPDATE StudentParticipation p
            SET p.initializationState = de.tum.cit.aet.artemis.exercise.domain.InitializationState.FINISHED
            WHERE p.id IN :ids AND p.initializationState = de.tum.cit.aet.artemis.exercise.domain.InitializationState.INITIALIZED
            """)
    void finishInitializedExamParticipations(List<Long> ids);

    // Real exams select the student's assigned exercises. Practice participations belong to one specific attempt.
    // Keep programming fields on a left join. Downcasting p in the projection filters out other exercise types.
    @Query("""
            SELECT p.id, p.exercise.id, p.initializationState, p.initializationDate, p.individualDueDate, p.attempt, s.id,
                   prog.id IS NOT NULL, prog.repositoryUri, prog.branch, prog.buildPlanId
            FROM StudentParticipation p
                LEFT JOIN ProgrammingExerciseStudentParticipation prog ON prog.id = p.id
                LEFT JOIN p.submissions s
            WHERE p.testRun = FALSE
                AND p.student.id = :studentId
                AND p.exercise.id IN :exerciseIds
                AND (s.id IS NULL OR s.id = (SELECT MAX(last.id) FROM p.submissions last))
            """)
    List<ExamParticipationRowDTO> findForRealExamConduction(long studentId, Set<Long> exerciseIds);

    @Query("""
            SELECT p.id, p.exercise.id, p.initializationState, p.initializationDate, p.individualDueDate, p.attempt, s.id,
                   prog.id IS NOT NULL, prog.repositoryUri, prog.branch, prog.buildPlanId
            FROM StudentExam se
                JOIN se.studentParticipations p
                LEFT JOIN ProgrammingExerciseStudentParticipation prog ON prog.id = p.id
                LEFT JOIN p.submissions s
            WHERE se.id = :studentExamId
                AND se.exam.examMode <> de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                AND p.testRun = FALSE
                AND (s.id IS NULL OR s.id = (SELECT MAX(last.id) FROM p.submissions last))
            """)
    List<ExamParticipationRowDTO> findForPracticeExamConduction(long studentExamId);
}
