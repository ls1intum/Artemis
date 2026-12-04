package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.QUIZ_GRACE_PERIOD_IN_SECONDS;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.core.repository.base.InteractiveQueryTimeout;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/** Scalar counts and bounded candidates for Home; no content or participation graphs are hydrated. */
@Repository
@Lazy
@Profile(PROFILE_CORE)
public interface ExerciseHomeRepository extends ArtemisJpaRepository<Exercise, Long> {

    String FROM = """
             FROM Exercise e LEFT JOIN e.exerciseVariantGroup g
             LEFT JOIN QuizExercise q ON q.id = e.id
            """;

    String ACCESSIBLE = """
             WHERE e.course.id = :courseId AND e.exerciseGroup IS NULL
             AND (COALESCE(e.course.onlineCourse, FALSE) = FALSE OR EXISTS (
                 SELECT l.id FROM LtiResourceLaunch l WHERE l.exercise = e AND l.user.id = :userId))
             AND (e.mode = de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.INDIVIDUAL OR EXISTS (
                 SELECT t.id FROM Team t JOIN t.students enrolledStudent WHERE t.exercise = e AND enrolledStudent.id = :userId))
            """;

    String VISIBLE = ACCESSIBLE + " AND (e.releaseDate IS NULL OR e.releaseDate <= :asOf) ";

    String OWNED = """
             ((p.student.id = :userId AND e.mode = de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.INDIVIDUAL)
               OR EXISTS (SELECT t.id FROM Team t JOIN t.students m WHERE t = p.team AND m.id = :userId))
            """;

    String COURSE_DUE = """
            COALESCE((SELECT MAX(p.individualDueDate) FROM StudentParticipation p
                WHERE p.exercise = e AND p.testRun = FALSE AND
            """ + OWNED + "), e.dueDate)";

    String JOINED_BATCH = """
            EXISTS (SELECT qs.id FROM QuizSubmission qs JOIN TREAT(qs.participation AS StudentParticipation) qp
                WHERE qs.quizBatch = b.id AND qp.exercise = e AND qp.testRun = FALSE AND qp.student.id = :userId)
            """;

    String RELEVANT_BATCH = "(q.quizMode = de.tum.cit.aet.artemis.quiz.domain.QuizMode.SYNCHRONIZED OR " + JOINED_BATCH + ")";

    String BATCH_DUE = "CAST((SELECT MAX(FUNCTION('timestampadd', SECOND, q.duration, b.startTime)) FROM QuizBatch b WHERE b.quizExercise = q AND " + RELEVANT_BATCH
            + ") AS ZonedDateTime)";

    String DUE = "COALESCE(" + BATCH_DUE + ", " + COURSE_DUE + ")";

    String PUBLICATION = """
            CASE WHEN e.releaseDate IS NULL THEN e.createdDate
                 WHEN e.createdDate IS NULL OR e.releaseDate > e.createdDate THEN e.releaseDate ELSE e.createdDate END
            """;

    String OWNED_AS_STUDENT = "p.student.id = :userId AND e.mode = de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.INDIVIDUAL";

    String OWNED_AS_TEAM_MEMBER = "p.team.id IN (SELECT t.id FROM Team t JOIN t.students m WHERE m.id = :userId)";

    String SUBMISSION_OF_EXERCISE = """
            EXISTS (SELECT s.id FROM Submission s JOIN TREAT(s.participation AS StudentParticipation) p
                WHERE s.submitted = TRUE AND p.testRun = FALSE AND p.exercise = e AND
            """;

    String SUBMISSION_IN_VARIANT_GROUP = """
            EXISTS (SELECT s.id FROM Submission s JOIN TREAT(s.participation AS StudentParticipation) p
                WHERE s.submitted = TRUE AND p.testRun = FALSE AND p.exercise.exerciseVariantGroup.id = g.id AND
            """;

    String SUBMITTED_EXERCISE = SUBMISSION_OF_EXERCISE + OWNED_AS_STUDENT + ") OR " + SUBMISSION_OF_EXERCISE + OWNED_AS_TEAM_MEMBER + ")";

    String SUBMITTED_VARIANT = SUBMISSION_IN_VARIANT_GROUP + OWNED_AS_STUDENT + ") OR " + SUBMISSION_IN_VARIANT_GROUP + OWNED_AS_TEAM_MEMBER + ")";

    /**
     * Whether the user, or a team of the user, submitted this exercise or any variant of its group.
     * Every branch is anchored on the user's own participations (student or team key) and has no OR
     * between differently indexed columns. The previous single EXISTS with an OR over the exercise, the
     * variant group and student/team ownership gave the planner no index to start from, so on production
     * it scanned all ~10 million submitted submissions once per exercise.
     */
    String SUBMITTED = "(" + SUBMITTED_EXERCISE + " OR (g.id IS NOT NULL AND (" + SUBMITTED_VARIANT + ")))";

    String ACTIVITY = """
            (SELECT MAX(COALESCE(s.submissionDate, p.initializationDate)) FROM StudentParticipation p LEFT JOIN p.submissions s
                WHERE p.exercise = e AND p.testRun = FALSE AND
            """ + OWNED + ")";

    String ACTIVE_BATCH = "EXISTS (SELECT b.id FROM QuizBatch b WHERE b.quizExercise = q AND b.startTime <= :asOf AND FUNCTION('timestampadd', SECOND, q.duration + "
            + QUIZ_GRACE_PERIOD_IN_SECONDS + ", b.startTime) > :asOf AND " + RELEVANT_BATCH + ")";

    String OPEN_ROW_FIELDS = " FROM (SELECT e.id AS id, e.title AS title, " + PUBLICATION + " AS publicationDate, " + BATCH_DUE + " AS batchDue, " + COURSE_DUE + " AS courseDue, "
            + ACTIVE_BATCH + " AS activeBatch, (q.id IS NULL OR q.quizMode = de.tum.cit.aet.artemis.quiz.domain.QuizMode.INDIVIDUAL) AS canStartWithoutBatch ";

    // A running batch is actionable through its grace period. Regular exercises and unstarted individual
    // quizzes use the course or personal deadline and may remain open indefinitely. Keep student and team
    // submission checks paired for each exercise or variant key so PostgreSQL can use the ownership indexes.
    String OPEN_ROWS = FROM + VISIBLE + " AND NOT (" + SUBMITTED_EXERCISE + ") AND (g.id IS NULL OR NOT (" + SUBMITTED_VARIANT + "))" + """
                     AND (e.startDate IS NULL OR e.startDate <= :asOf)) h
            WHERE (h.activeBatch = TRUE OR (h.canStartWithoutBatch = TRUE AND h.batchDue IS NULL AND COALESCE(h.courseDue > :asOf, TRUE)))
            """;

    String OPEN_ITEM = """
            SELECT h.id AS id, h.title AS title, COALESCE(h.batchDue, h.courseDue) AS dueDate,
                   h.publicationDate AS publicationDate,
            """;

    String OPEN_PUBLICATION_ITEM = OPEN_ITEM + "h.publicationDate AS activityAt" + OPEN_ROW_FIELDS + OPEN_ROWS;

    String FEEDBACK = """
            (SELECT MAX(CASE WHEN TYPE(e) = QuizExercise THEN CASE WHEN e.dueDate > r.completionDate THEN e.dueDate ELSE r.completionDate END
                 WHEN r.assessmentType IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC,
                      de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA) THEN r.completionDate
                 WHEN e.assessmentDueDate > r.completionDate THEN e.assessmentDueDate ELSE r.completionDate END)
             FROM Result r JOIN r.submission s JOIN TREAT(s.participation AS StudentParticipation) p
             WHERE p.exercise = e AND p.testRun = FALSE AND r.rated = TRUE AND r.completionDate IS NOT NULL AND r.completionDate <= :asOf
               AND (TYPE(e) <> QuizExercise OR e.dueDate <= :asOf)
               AND (TYPE(e) = QuizExercise OR r.assessmentType IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC,
                    de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
                    OR e.assessmentDueDate IS NULL OR e.assessmentDueDate <= :asOf)
               AND
            """ + OWNED + ")";

    String SELECT = "SELECT e.id AS id, e.title AS title, " + DUE + " AS dueDate, " + PUBLICATION + " AS publicationDate, ";

    interface Counts {

        long getReleased();

        long getSubmitted();

        long getDue();

        long getDueSubmitted();
    }

    interface Item {

        long getId();

        String getTitle();

        @Nullable
        ZonedDateTime getDueDate();

        @Nullable
        ZonedDateTime getPublicationDate();

        @Nullable
        ZonedDateTime getActivityAt();
    }

    interface Changes {

        @Nullable
        ZonedDateTime getReleaseDate();

        @Nullable
        ZonedDateTime getStartDate();

        @Nullable
        ZonedDateTime getDueDate();

        @Nullable
        ZonedDateTime getDueOutsideWindow();

        @Nullable
        ZonedDateTime getFeedbackDate();

        @Nullable
        ZonedDateTime getQuizFeedbackDate();
    }

    @InteractiveQueryTimeout
    @Query("""
            SELECT MIN(CASE WHEN h.releaseDate > :asOf THEN h.releaseDate END) AS releaseDate,
                   MIN(CASE WHEN h.startDate > :asOf THEN h.startDate END) AS startDate,
                   MIN(CASE WHEN h.dueDate > :asOf THEN h.dueDate END) AS dueDate,
                   MIN(CASE WHEN h.dueDate > :dueSoon THEN h.dueDate END) AS dueOutsideWindow,
                   MIN(h.feedbackDate) AS feedbackDate, MIN(h.quizFeedbackDate) AS quizFeedbackDate
            FROM (SELECT e.releaseDate AS releaseDate,
                         CASE WHEN e.releaseDate IS NULL OR e.releaseDate <= :asOf THEN e.startDate END AS startDate,
                         CASE WHEN e.releaseDate IS NULL OR e.releaseDate <= :asOf THEN
            """ + DUE + """
                         END AS dueDate,
                         CASE WHEN (e.releaseDate IS NULL OR e.releaseDate <= :asOf) AND q.id IS NULL AND e.assessmentDueDate > :asOf AND EXISTS (
                             SELECT r.id FROM Result r JOIN r.submission s JOIN TREAT(s.participation AS StudentParticipation) p
                             WHERE p.exercise = e AND p.testRun = FALSE AND r.rated = TRUE AND r.completionDate IS NOT NULL AND r.completionDate <= :asOf AND
            """ + OWNED + """
                             AND NOT (TYPE(e) = ProgrammingExercise AND r.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC))
                             THEN e.assessmentDueDate END AS feedbackDate,
                         CASE WHEN (e.releaseDate IS NULL OR e.releaseDate <= :asOf) AND q.id IS NOT NULL AND e.dueDate > :asOf
                             THEN e.dueDate END AS quizFeedbackDate
            """ + FROM + ACCESSIBLE + ") h")
    Changes findChanges(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf, @Param("dueSoon") ZonedDateTime dueSoon);

    @InteractiveQueryTimeout
    @Query("SELECT MIN(b.startTime) " + FROM + " JOIN QuizBatch b ON b.quizExercise=q " + VISIBLE + " AND b.startTime > :asOf AND " + RELEVANT_BATCH)
    @Nullable
    ZonedDateTime findNextQuizBatchStart(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf);

    @InteractiveQueryTimeout
    @Query("SELECT CAST(MIN(FUNCTION('timestampadd', SECOND, q.duration + " + QUIZ_GRACE_PERIOD_IN_SECONDS + ", b.startTime)) AS ZonedDateTime) " + FROM
            + " JOIN QuizBatch b ON b.quizExercise=q " + VISIBLE + " AND FUNCTION('timestampadd', SECOND, q.duration + " + QUIZ_GRACE_PERIOD_IN_SECONDS
            + ", b.startTime) > :asOf AND " + RELEVANT_BATCH)
    @Nullable
    ZonedDateTime findNextQuizBatchEnd(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf);

    // The derived table gives each visible exercise one group key, effective deadline and submission flag.
    // Keep the indexed submission checks in SUBMITTED shared with the other Home queries.
    @InteractiveQueryTimeout
    @Query("""
            SELECT COUNT(DISTINCT h.groupKey) AS released,
                   COUNT(DISTINCT CASE WHEN h.submitted THEN h.groupKey END) AS submitted,
                   COUNT(DISTINCT CASE WHEN h.dueDate > :asOf AND h.dueDate <= :dueSoon THEN h.groupKey END) AS due,
                   COUNT(DISTINCT CASE WHEN h.submitted AND h.dueDate > :asOf AND h.dueDate <= :dueSoon THEN h.groupKey END) AS dueSubmitted
            FROM (SELECT COALESCE(g.id, -e.id) AS groupKey,
            """ + DUE + " AS dueDate, " + SUBMITTED + " AS submitted " + FROM + VISIBLE + ") h")
    Counts countForHome(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf, @Param("dueSoon") ZonedDateTime dueSoon);

    @InteractiveQueryTimeout
    @Query(OPEN_PUBLICATION_ITEM + " AND COALESCE(h.batchDue, h.courseDue) <= :dueSoon ORDER BY dueDate, h.id LIMIT 1")
    List<Item> findDeadline(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf, @Param("dueSoon") ZonedDateTime dueSoon);

    @InteractiveQueryTimeout
    @Query(OPEN_ITEM + "h.activityAt AS activityAt" + OPEN_ROW_FIELDS + ", " + ACTIVITY + " AS activityAt " + OPEN_ROWS
            + " AND h.activityAt IS NOT NULL ORDER BY activityAt DESC, h.id LIMIT 1")
    List<Item> findInProgress(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf);

    @InteractiveQueryTimeout
    @Query(SELECT + FEEDBACK + " AS activityAt " + FROM + VISIBLE + " AND " + FEEDBACK + " > :since ORDER BY activityAt DESC, e.id")
    List<Item> findFeedback(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf, @Param("since") ZonedDateTime since,
            Pageable pageable);

    @InteractiveQueryTimeout
    @Query(SELECT + PUBLICATION + " AS activityAt " + FROM + VISIBLE + " AND " + PUBLICATION + " > :since AND " + PUBLICATION + " <= :asOf ORDER BY activityAt DESC, e.id")
    List<Item> findUpdates(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf, @Param("since") ZonedDateTime since,
            Pageable pageable);

    @InteractiveQueryTimeout
    @Query(OPEN_PUBLICATION_ITEM + " AND h.publicationDate > :since AND h.publicationDate <= :asOf ORDER BY activityAt DESC, h.id LIMIT 1")
    List<Item> findNewAction(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf, @Param("since") ZonedDateTime since);

    @InteractiveQueryTimeout
    @Query(OPEN_PUBLICATION_ITEM + " ORDER BY dueDate NULLS LAST, h.id LIMIT 1")
    List<Item> findAvailableAction(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf);
}
