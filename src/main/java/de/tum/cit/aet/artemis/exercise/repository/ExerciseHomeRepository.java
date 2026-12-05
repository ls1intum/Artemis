package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.sql.Timestamp;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/** Scalar counts and bounded candidates for Home. */
@Repository
@Lazy
@Profile(PROFILE_CORE)
public interface ExerciseHomeRepository extends ArtemisJpaRepository<Exercise, Long> {

    interface Row {

        long getReleased();

        long getSubmitted();

        long getDue();

        long getDueSubmitted();

        @Nullable
        Timestamp getReleaseDate();

        @Nullable
        Timestamp getStartDate();

        @Nullable
        Timestamp getDueDate();

        @Nullable
        Timestamp getDueOutsideWindow();

        @Nullable
        Timestamp getFeedbackDate();

        @Nullable
        Timestamp getQuizFeedbackDate();

        @Nullable
        Timestamp getNextBatchStart();

        @Nullable
        Timestamp getNextBatchClose();

        @Nullable
        String getCandidateKind();

        @Nullable
        Long getExerciseId();

        @Nullable
        String getTitle();

        @Nullable
        Timestamp getEffectiveDueDate();

        @Nullable
        Timestamp getActivityAt();
    }

    /**
     * Computes activity, deadlines and feedback once for the accessible exercises before ranking candidates. The summary is
     * present even when there are no candidates. When there are candidates, each row carries the same summary.
     * Dates are stored as UTC timestamps without a time zone. Matching the database type in the CTE preserves UTC
     * during comparisons and aggregation regardless of the database session's time zone.
     * <p>
     * Submission status includes other exercises in a visible variant group, whether or not those exercises are themselves
     * visible. Student and team ownership use separate indexed lookups. The distinct projections keep the reused CTEs
     * materialized on MySQL, which omits the materialization hint.
     *
     * @param courseId         the course to summarize
     * @param userId           the student to summarize it for
     * @param asOf             the snapshot time
     * @param dueSoon          the inclusive cutoff for upcoming deadlines
     * @param since            the exclusive baseline for new feedback and exercises
     * @param quizGraceSeconds the length of the quiz grace period in seconds
     * @return the summary and up to one row per candidate kind plus three updates
     */
    @Query("""
            WITH myTeams AS MATERIALIZED (
                SELECT t.id AS teamId, t.exercise.id AS exerciseId
                FROM Team t JOIN t.students m
                WHERE m.id = :userId
            ), eligibleExercises AS MATERIALIZED (
                SELECT DISTINCT e.id AS exerciseId, e.title AS title, e.exerciseVariantGroup.id AS variantGroupId,
                       CAST(e.releaseDate AS Timestamp) AS releaseDate, CAST(e.startDate AS Timestamp) AS startDate,
                       CAST(e.dueDate AS Timestamp) AS courseDueDate, CAST(e.assessmentDueDate AS Timestamp) AS assessmentDueDate,
                       CAST(CASE WHEN e.releaseDate IS NULL THEN e.createdDate
                            WHEN e.createdDate IS NULL OR e.releaseDate > e.createdDate THEN e.releaseDate ELSE e.createdDate END AS Timestamp) AS publicationDate,
                       (e.releaseDate IS NULL OR e.releaseDate <= CAST(:asOf AS Timestamp)) AS released,
                       CASE WHEN e.mode = de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.INDIVIDUAL THEN TRUE ELSE FALSE END AS individual,
                       (TYPE(e) = QuizExercise) AS quiz,
                       (TYPE(e) = ProgrammingExercise) AS programming,
                       q.quizMode AS quizMode, q.duration AS quizDuration
                FROM Exercise e LEFT JOIN QuizExercise q ON q.id = e.id
                WHERE e.course.id = :courseId AND e.exerciseGroup IS NULL
                  AND (COALESCE(e.course.onlineCourse, FALSE) = FALSE OR EXISTS (
                      SELECT 1 FROM LtiResourceLaunch l WHERE l.exercise.id = e.id AND l.user.id = :userId))
                  AND (e.mode = de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.INDIVIDUAL OR e.id IN (SELECT t.exerciseId FROM myTeams t))
            ), participationScope AS (
                SELECT a.exerciseId AS exerciseId, a.variantGroupId AS variantGroupId
                FROM eligibleExercises a
                WHERE a.released AND a.variantGroupId IS NULL
                UNION ALL
                SELECT e.id AS exerciseId, e.exerciseVariantGroup.id AS variantGroupId
                FROM Exercise e
                WHERE e.exerciseVariantGroup.id IN (SELECT a.variantGroupId FROM eligibleExercises a WHERE a.released AND a.variantGroupId IS NOT NULL)
            ), ownedParticipations AS MATERIALIZED (
                SELECT p.id AS participationId, scope.exerciseId AS exerciseId, scope.variantGroupId AS variantGroupId,
                       CAST(p.individualDueDate AS Timestamp) AS individualDueDate, CAST(p.initializationDate AS Timestamp) AS initializationDate, TRUE AS studentOwner
                FROM StudentParticipation p JOIN participationScope scope ON scope.exerciseId = p.exercise.id
                WHERE p.student.id = :userId AND p.testRun = FALSE
                UNION ALL
                SELECT p.id AS participationId, scope.exerciseId AS exerciseId, scope.variantGroupId AS variantGroupId,
                       CAST(p.individualDueDate AS Timestamp) AS individualDueDate, CAST(p.initializationDate AS Timestamp) AS initializationDate, FALSE AS studentOwner
                FROM StudentParticipation p JOIN participationScope scope ON scope.exerciseId = p.exercise.id
                WHERE p.team.id IN (SELECT t.teamId FROM myTeams t) AND p.testRun = FALSE
            ), ownedWork AS MATERIALIZED (
                SELECT DISTINCT p.participationId AS participationId, p.exerciseId AS exerciseId, p.variantGroupId AS variantGroupId, p.studentOwner AS studentOwner,
                       p.individualDueDate AS individualDueDate, p.initializationDate AS initializationDate,
                       s.id AS submissionId, s.submitted AS submitted, CAST(s.submissionDate AS Timestamp) AS submissionDate
                FROM ownedParticipations p LEFT JOIN Submission s ON s.participation.id = p.participationId
            ), submittedWork AS (
                SELECT COALESCE(w.variantGroupId, -w.exerciseId) AS workId,
                       MAX(CASE WHEN w.studentOwner THEN 1 ELSE 0 END) AS hasStudentSubmission,
                       MAX(CASE WHEN w.studentOwner THEN 0 ELSE 1 END) AS hasTeamSubmission
                FROM ownedWork w
                WHERE w.submitted = TRUE
                GROUP BY COALESCE(w.variantGroupId, -w.exerciseId)
            ), participationFacts AS (
                SELECT w.exerciseId AS exerciseId, MAX(w.individualDueDate) AS individualDueDate,
                       MAX(COALESCE(w.submissionDate, w.initializationDate)) AS activityAt
                FROM ownedWork w JOIN eligibleExercises a ON a.exerciseId = w.exerciseId
                WHERE a.released AND (a.individual OR NOT w.studentOwner)
                GROUP BY w.exerciseId
            ), joinedBatches AS (
                SELECT DISTINCT p.exerciseId AS exerciseId, qs.quizBatch AS batchId
                FROM ownedParticipations p JOIN QuizSubmission qs ON qs.participation.id = p.participationId
                WHERE p.studentOwner AND qs.quizBatch IS NOT NULL
            ), batchTimes AS MATERIALIZED (
                SELECT a.exerciseId AS exerciseId, CAST(b.startTime AS Timestamp) AS batchStart,
                       TIMESTAMPADD(SECOND, a.quizDuration, CAST(b.startTime AS Timestamp)) AS batchDue,
                       TIMESTAMPADD(SECOND, a.quizDuration + :quizGraceSeconds, CAST(b.startTime AS Timestamp)) AS batchClose
                FROM QuizBatch b JOIN eligibleExercises a ON a.exerciseId = b.quizExercise.id
                LEFT JOIN joinedBatches j ON j.exerciseId = a.exerciseId AND j.batchId = b.id
                WHERE a.released AND a.quiz AND (a.quizMode = de.tum.cit.aet.artemis.quiz.domain.QuizMode.SYNCHRONIZED OR j.batchId IS NOT NULL)
            ), batchFacts AS (
                SELECT b.exerciseId AS exerciseId, MAX(b.batchDue) AS batchDue, MAX(b.batchClose) AS batchClose,
                       MAX(CASE WHEN b.batchStart <= :asOf AND b.batchClose > :asOf THEN 1 ELSE 0 END) AS activeBatch,
                       MIN(CASE WHEN b.batchStart > :asOf THEN b.batchStart END) AS nextBatchStart,
                       MIN(CASE WHEN b.batchClose > :asOf THEN b.batchClose END) AS nextBatchClose
                FROM batchTimes b
                GROUP BY b.exerciseId
            ), feedbackFacts AS (
                SELECT w.exerciseId AS exerciseId,
                       CAST(MAX(CASE
                           WHEN a.quiz THEN CASE WHEN a.courseDueDate <= :asOf
                               THEN CASE WHEN a.courseDueDate > r.completionDate THEN a.courseDueDate ELSE r.completionDate END END
                           WHEN r.assessmentType IN (
                               de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC,
                               de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA) THEN r.completionDate
                           WHEN a.assessmentDueDate IS NULL OR a.assessmentDueDate <= :asOf
                               THEN CASE WHEN a.assessmentDueDate > r.completionDate THEN a.assessmentDueDate ELSE r.completionDate END
                           END) AS Timestamp) AS feedbackAt,
                       MAX(CASE WHEN NOT a.quiz AND a.assessmentDueDate > :asOf
                           AND NOT (a.programming AND r.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC)
                           THEN a.assessmentDueDate END) AS nextFeedback
                FROM ownedWork w JOIN Result r ON r.submission.id = w.submissionId
                JOIN eligibleExercises a ON a.exerciseId = w.exerciseId
                WHERE a.released AND (a.individual OR NOT w.studentOwner) AND r.rated = TRUE AND r.completionDate <= CAST(:asOf AS Timestamp)
                GROUP BY w.exerciseId
            ), exerciseFacts AS MATERIALIZED (
                SELECT DISTINCT a.exerciseId AS exerciseId, a.title AS title, a.released AS released, a.releaseDate AS releaseDate, a.startDate AS startDate,
                       a.publicationDate AS publicationDate, COALESCE(a.variantGroupId, -a.exerciseId) AS workId,
                       COALESCE(b.batchDue, p.individualDueDate, a.courseDueDate) AS effectiveDue,
                       p.activityAt AS activityAt, f.feedbackAt AS feedbackAt, f.nextFeedback AS nextFeedback,
                       CASE WHEN a.quiz THEN a.courseDueDate END AS quizFeedbackDate,
                       b.nextBatchStart AS nextBatchStart, b.nextBatchClose AS nextBatchClose,
                       (COALESCE(s.hasTeamSubmission, 0) = 1 OR (a.individual AND COALESCE(s.hasStudentSubmission, 0) = 1)) AS submitted,
                       (a.released AND (a.startDate IS NULL OR a.startDate <= :asOf)
                           AND (COALESCE(b.batchClose, p.individualDueDate, a.courseDueDate) IS NULL
                               OR COALESCE(b.batchClose, p.individualDueDate, a.courseDueDate) > :asOf)
                           AND (NOT a.quiz OR (a.quizMode = de.tum.cit.aet.artemis.quiz.domain.QuizMode.INDIVIDUAL AND b.batchDue IS NULL)
                               OR COALESCE(b.activeBatch, 0) = 1)) AS actionable
                FROM eligibleExercises a
                LEFT JOIN participationFacts p ON p.exerciseId = a.exerciseId
                LEFT JOIN submittedWork s ON s.workId = COALESCE(a.variantGroupId, -a.exerciseId)
                LEFT JOIN batchFacts b ON b.exerciseId = a.exerciseId
                LEFT JOIN feedbackFacts f ON f.exerciseId = a.exerciseId
            ), totals AS (
                SELECT COUNT(DISTINCT CASE WHEN f.released THEN f.workId END) AS released,
                       COUNT(DISTINCT CASE WHEN f.released AND f.submitted THEN f.workId END) AS submitted,
                       COUNT(DISTINCT CASE WHEN f.released AND f.effectiveDue > :asOf AND f.effectiveDue <= :dueSoon THEN f.workId END) AS due,
                       COUNT(DISTINCT CASE WHEN f.released AND f.effectiveDue > :asOf AND f.effectiveDue <= :dueSoon AND f.submitted THEN f.workId END) AS dueSubmitted,
                       MIN(CASE WHEN f.releaseDate > :asOf THEN f.releaseDate END) AS releaseDate,
                       MIN(CASE WHEN f.released AND f.startDate > :asOf THEN f.startDate END) AS startDate,
                       MIN(CASE WHEN f.released AND f.effectiveDue > :asOf THEN f.effectiveDue END) AS dueDate,
                       MIN(CASE WHEN f.released AND f.effectiveDue > :dueSoon THEN f.effectiveDue END) AS dueOutsideWindow,
                       MIN(f.nextFeedback) AS feedbackDate,
                       MIN(CASE WHEN f.released AND f.quizFeedbackDate > :asOf THEN f.quizFeedbackDate END) AS quizFeedbackDate,
                       MIN(f.nextBatchStart) AS nextBatchStart, MIN(f.nextBatchClose) AS nextBatchClose
                FROM exerciseFacts f
            ), candidates AS (
                (SELECT 'DEADLINE_SOON' AS kind, 1 AS kindOrder, f.exerciseId AS exerciseId, f.title AS title, f.effectiveDue AS effectiveDue,
                        f.publicationDate AS activityAt
                    FROM exerciseFacts f
                    WHERE f.actionable AND NOT f.submitted AND f.effectiveDue <= :dueSoon
                    ORDER BY f.effectiveDue, f.exerciseId FETCH FIRST 1 ROW ONLY)
                UNION ALL
                (SELECT 'IN_PROGRESS', 2, f.exerciseId, f.title, f.effectiveDue, f.activityAt
                    FROM exerciseFacts f
                    WHERE f.actionable AND NOT f.submitted AND f.activityAt IS NOT NULL
                    ORDER BY f.activityAt DESC, f.exerciseId FETCH FIRST 1 ROW ONLY)
                UNION ALL
                (SELECT 'NEW_FEEDBACK', 3, f.exerciseId, f.title, f.effectiveDue, f.feedbackAt
                    FROM exerciseFacts f
                    WHERE f.released AND f.feedbackAt > :since
                    ORDER BY f.feedbackAt DESC, f.exerciseId FETCH FIRST 1 ROW ONLY)
                UNION ALL
                (SELECT 'NEW_EXERCISE', 4, f.exerciseId, f.title, f.effectiveDue, f.publicationDate
                    FROM exerciseFacts f
                    WHERE f.actionable AND NOT f.submitted AND f.publicationDate > :since AND f.publicationDate <= :asOf
                    ORDER BY f.publicationDate DESC, f.exerciseId FETCH FIRST 1 ROW ONLY)
                UNION ALL
                (SELECT 'CAUGHT_UP', 5, f.exerciseId, f.title, f.effectiveDue, f.publicationDate
                    FROM exerciseFacts f
                    WHERE f.actionable AND NOT f.submitted
                    ORDER BY f.effectiveDue NULLS LAST, f.exerciseId FETCH FIRST 1 ROW ONLY)
                UNION ALL
                (SELECT 'UPDATE', 6, f.exerciseId, f.title, f.effectiveDue, f.publicationDate
                    FROM exerciseFacts f
                    WHERE f.released AND f.publicationDate > :since AND f.publicationDate <= :asOf
                    ORDER BY f.publicationDate DESC, f.exerciseId FETCH FIRST 3 ROWS ONLY)
            )
            SELECT t.released AS released, t.submitted AS submitted, t.due AS due, t.dueSubmitted AS dueSubmitted,
                   t.releaseDate AS releaseDate, t.startDate AS startDate, t.dueDate AS dueDate, t.dueOutsideWindow AS dueOutsideWindow,
                   t.feedbackDate AS feedbackDate, t.quizFeedbackDate AS quizFeedbackDate, t.nextBatchStart AS nextBatchStart, t.nextBatchClose AS nextBatchClose,
                   c.kind AS candidateKind, c.exerciseId AS exerciseId, c.title AS title, c.effectiveDue AS effectiveDueDate, c.activityAt AS activityAt
            FROM totals t
                LEFT JOIN candidates c ON TRUE
            ORDER BY c.kindOrder, c.activityAt DESC, c.exerciseId
            """)
    List<Row> findHomeSummary(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") Timestamp asOf, @Param("dueSoon") Timestamp dueSoon,
            @Param("since") Timestamp since, @Param("quizGraceSeconds") int quizGraceSeconds);
}
