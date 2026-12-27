package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.assessment.dto.ExerciseCourseScoreDTO;
import de.tum.cit.aet.artemis.calendar.dto.NonQuizExerciseCalendarEventDTO;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exam.web.ExamResource;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.DashboardExerciseRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseCategoryDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionCountsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionInfoDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDueDateRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseForCourseOverviewDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseIdAndTitleDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTitleDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeCountDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeCourseDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeMetricsEntry;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseWithExerciseGroupIdDTO;
import de.tum.cit.aet.artemis.exercise.dto.UpcomingExerciseDTO;

/**
 * Spring Data JPA repository for the Exercise entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ExerciseRepository extends ArtemisJpaRepository<Exercise, Long>, ExerciseStatisticsRepository {

    @Query("""
            SELECT e
            FROM Exercise e
                LEFT JOIN FETCH e.categories
                LEFT JOIN FETCH e.course
                LEFT JOIN FETCH e.exerciseVariantGroup
            WHERE e.course.id = :courseId
            """)
    Set<Exercise> findByCourseIdWithCategories(@Param("courseId") Long courseId);

    /**
     * Projects the scalar exercise data needed by the course overview and its score calculation. Categories and the
     * requesting user's participations are deliberately queried separately so this row is not multiplied by either
     * collection.
     *
     * @param courseId          the course whose exercises are projected
     * @param calculationTime   the instant used for the student visibility rule
     * @param includeUnreleased whether unreleased exercises are visible to the requesting user
     * @param requireLtiLaunch  whether an online-course exercise requires a prior LTI launch by the user
     * @param userLogin         the requesting user's login for the LTI-launch check
     * @return the projected exercise details
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseForCourseOverviewDTO(
                TYPE(exercise),
                exercise.id,
                exercise.title,
                exercise.maxPoints,
                exercise.bonusPoints,
                exercise.releaseDate,
                exercise.startDate,
                exercise.dueDate,
                exercise.assessmentDueDate,
                exercise.assessmentType,
                exercise.difficulty,
                exercise.mode,
                exercise.includedInOverallScore,
                exercise.presentationScoreEnabled,
                COALESCE(athenaConfig.formativeFeedbackEnabled, FALSE),
                programmingExercise.allowOnlineEditor,
                programmingExercise.allowOfflineIde,
                programmingExercise.staticCodeAnalysisEnabled,
                programmingExercise.buildAndTestStudentSubmissionsAfterDueDate,
                variantGroup.id,
                variantGroup.title,
                variantGroup.maxPoints,
                variantGroup.releaseDate,
                variantGroup.startDate,
                variantGroup.dueDate,
                variantGroup.assessmentDueDate,
                variantGroup.exampleSolutionPublicationDate)
            FROM Exercise exercise
                LEFT JOIN ProgrammingExercise programmingExercise ON exercise.id = programmingExercise.id
                LEFT JOIN exercise.exerciseVariantGroup variantGroup
                LEFT JOIN exercise.course course
                LEFT JOIN CourseAthenaConfig athenaConfig ON athenaConfig.course = course
            WHERE exercise.course.id = :courseId
                AND (:includeUnreleased = TRUE OR exercise.releaseDate IS NULL OR exercise.releaseDate <= :calculationTime)
                AND (:requireLtiLaunch = FALSE OR EXISTS (
                    SELECT launch
                    FROM LtiResourceLaunch launch
                    WHERE launch.exercise = exercise
                        AND launch.user.login = :userLogin
                ))
            """)
    List<ExerciseForCourseOverviewDTO> findForCourseOverview(@Param("courseId") long courseId, @Param("calculationTime") ZonedDateTime calculationTime,
            @Param("includeUnreleased") boolean includeUnreleased, @Param("requireLtiLaunch") boolean requireLtiLaunch, @Param("userLogin") String userLogin);

    /**
     * Projects categories independently from exercise details to keep both query result matrices narrow.
     *
     * @param exerciseIds the visible exercise ids
     * @return one row per exercise/category pair
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseCategoryDTO(exercise.id, category)
            FROM Exercise exercise
                JOIN exercise.categories category
            WHERE exercise.id IN :exerciseIds
            """)
    List<ExerciseCategoryDTO> findCategoriesForCourseOverview(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Projects the three fields used by the Iris context picker and applies the same release/LTI visibility rules as
     * the course overview. The online-course check is evaluated through the exercise's course in SQL, so no course or
     * exercise entity has to be hydrated.
     *
     * @param courseId          the course whose visible exercise titles are projected
     * @param calculationTime   the instant used to evaluate release dates
     * @param includeUnreleased whether the requesting user may see exercises before their release
     * @param userLogin         the requesting user's login for the online-course LTI-launch check
     * @return the visible exercise identifiers, titles, and types
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseTitleDTO(
                exercise.id,
                exercise.title,
                TYPE(exercise))
            FROM Exercise exercise
            WHERE exercise.course.id = :courseId
                AND (:includeUnreleased = TRUE OR exercise.releaseDate IS NULL OR exercise.releaseDate <= :calculationTime)
                AND (:includeUnreleased = TRUE OR COALESCE(exercise.course.onlineCourse, FALSE) = FALSE OR EXISTS (
                    SELECT launch
                    FROM LtiResourceLaunch launch
                    WHERE launch.exercise = exercise
                        AND launch.user.login = :userLogin
                ))
            """)
    Set<ExerciseTitleDTO> findTitlesVisibleToUser(@Param("courseId") long courseId, @Param("calculationTime") ZonedDateTime calculationTime,
            @Param("includeUnreleased") boolean includeUnreleased, @Param("userLogin") String userLogin);

    /**
     * Finds quiz exercises for which the requesting student's relevant batch has started. Synchronized quizzes use
     * their shared batch; batched and individual quizzes use the batch linked to the student's submission. Returning
     * only exercise ids keeps the batch projection to the single boolean the overview consumes.
     *
     * @param quizExerciseIds the visible quiz exercises to inspect
     * @param studentId       the requesting student whose batch is relevant
     * @param calculationTime the instant used to decide whether a batch has started
     * @return the ids of quiz exercises with a started relevant batch
     */
    @Query("""
            SELECT DISTINCT batch.quizExercise.id
            FROM QuizBatch batch
            WHERE batch.quizExercise.id IN :quizExerciseIds
                AND batch.startTime IS NOT NULL
                AND batch.startTime < :calculationTime
                AND (batch.quizExercise.quizMode = de.tum.cit.aet.artemis.quiz.domain.QuizMode.SYNCHRONIZED OR EXISTS (
                    SELECT submission.id
                    FROM QuizSubmission submission
                        JOIN TREAT(submission.participation AS StudentParticipation) participation
                    WHERE submission.quizBatch = batch.id
                        AND participation.student.id = :studentId
                ))
            """)
    Set<Long> findStartedQuizExerciseIdsForCourseOverview(@Param("quizExerciseIds") Set<Long> quizExerciseIds, @Param("studentId") long studentId,
            @Param("calculationTime") ZonedDateTime calculationTime);

    // Fetch all courses together. Do not select the problem statement, repository URLs or unreleased student solutions.
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.DashboardExerciseRowDTO(
                e.course.id,
                NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseForCourseOverviewDTO(
                    TYPE(e), e.id, e.title, e.maxPoints, e.bonusPoints, e.releaseDate, e.startDate, e.dueDate,
                    e.assessmentDueDate, e.assessmentType, e.difficulty, e.mode, e.includedInOverallScore,
                    e.presentationScoreEnabled, FALSE, p.allowOnlineEditor, p.allowOfflineIde, p.staticCodeAnalysisEnabled,
                    p.buildAndTestStudentSubmissionsAfterDueDate, g.id, g.title, g.maxPoints, g.releaseDate,
                    g.startDate, g.dueDate, g.assessmentDueDate, g.exampleSolutionPublicationDate),
                e.exampleSolutionPublicationDate,
                CASE WHEN e.course.id IN :staffCourseIds THEN e.gradingInstructions END,
                CASE WHEN e.course.id IN :staffCourseIds OR e.exampleSolutionPublicationDate < :now
                    THEN COALESCE(t.exampleSolution, f.exampleSolution) END,
                CASE WHEN e.course.id IN :staffCourseIds OR e.exampleSolutionPublicationDate < :now THEN m.exampleSolutionModel END,
                CASE WHEN e.course.id IN :staffCourseIds OR e.exampleSolutionPublicationDate < :now THEN m.exampleSolutionExplanation END,
                p.allowOnlineIde, p.programmingLanguage, p.showTestNamesToStudents, p.maxStaticCodeAnalysisPenalty)
            FROM Exercise e
                LEFT JOIN e.exerciseVariantGroup g
                LEFT JOIN ProgrammingExercise p ON p.id = e.id
                LEFT JOIN TextExercise t ON t.id = e.id
                LEFT JOIN FileUploadExercise f ON f.id = e.id
                LEFT JOIN ModelingExercise m ON m.id = e.id
            WHERE e.course.id IN :courseIds
                AND (e.course.id IN :staffCourseIds OR e.releaseDate IS NULL OR e.releaseDate <= :now)
            """)
    List<DashboardExerciseRowDTO> findDashboardExercises(Set<Long> courseIds, Set<Long> staffCourseIds, ZonedDateTime now);

    @EntityGraph(attributePaths = "exerciseVariantGroup")
    Set<Exercise> findByCourseIdIn(Set<Long> courseIds);

    @Query("""
            SELECT CASE WHEN eg.id IS NOT NULL THEN exam.course.id ELSE e.course.id END
            FROM Exercise e
                LEFT JOIN e.exerciseGroup eg
                LEFT JOIN eg.exam exam
            WHERE e.id = :exerciseId
            """)
    Optional<Long> findCourseIdByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT e
            FROM Exercise e
                LEFT JOIN FETCH e.categories
            WHERE e.id IN :exerciseIds
            """)
    Set<Exercise> findByExerciseIdsWithCategories(@Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT e
            FROM Exercise e
            WHERE e.course.id = :courseId
                AND e.mode = de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.TEAM
            """)
    Set<Exercise> findAllTeamExercisesByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT e
            FROM Exercise e
            WHERE e.course.id = :courseId
            """)
    Set<Exercise> findAllExercisesByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT e
            FROM Exercise e
            WHERE e.course.id = :courseId
                AND (e.releaseDate <=:now  OR e.releaseDate IS NULL)
            """)
    Set<Exercise> findAllReleasedExercisesByCourseId(@Param("courseId") long courseId, @Param("now") ZonedDateTime now);

    @Query("""
            SELECT e
            FROM Exercise e
                LEFT JOIN FETCH e.competencyLinks cl
                LEFT JOIN FETCH cl.competency
            WHERE e.id = :exerciseId
            """)
    Optional<Exercise> findWithCompetenciesById(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT e.id, TYPE(e), e.title, e.releaseDate, e.dueDate, c.id, c.title
            FROM Exercise e
                JOIN e.course c
            WHERE c.testCourse = FALSE
                AND e.dueDate >= :now
            ORDER BY e.dueDate ASC
            """)
    List<UpcomingExerciseDTO> findAllExercisesWithCurrentOrUpcomingDueDate(@Param("now") ZonedDateTime now);

    /**
     * Return the number of active exercises, grouped by exercise type
     * If for one exercise type no exercise is active, the result WILL NOT contain an entry for that exercise type.
     *
     * @param now the current time
     * @return a set of ExerciseTypeMetricsEntries, one for each exercise type
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeMetricsEntry(
                TYPE(e),
                COUNT(e.id)
            )
            FROM Exercise e
            WHERE e.course.testCourse = FALSE
                AND (e.dueDate >= :now OR e.dueDate IS NULL)
                AND (e.releaseDate <= :now OR e.releaseDate IS NULL)
            GROUP BY TYPE(e)
            """)
    Set<ExerciseTypeMetricsEntry> countActiveExercisesGroupByExerciseType(@Param("now") ZonedDateTime now);

    /**
     * Return the number of exercises, grouped by exercise type
     * If for one exercise type no exercise exists, the result WILL NOT contain an entry for that exercise type.
     *
     * @return a set of ExerciseTypeMetricsEntries, one for each exercise type
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeMetricsEntry(
                TYPE(e),
                COUNT(e.id)
            )
            FROM Exercise e
            WHERE e.course.testCourse = FALSE
            GROUP BY TYPE(e)
            """)
    Set<ExerciseTypeMetricsEntry> countExercisesGroupByExerciseType();

    /**
     * Return the number of exercises that will end between minDate and maxDate, grouped by exercise type
     * If for one exercise type no exercise will end, the result WILL NOT contain an entry for that exercise type.
     *
     * @param minDate the minimum due date
     * @param maxDate the maximum due date
     * @return a set of ExerciseTypeMetricsEntries, one for each exercise type
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeMetricsEntry(
                TYPE(e),
                COUNT(e.id)
            )
            FROM Exercise e
            WHERE e.course.testCourse = FALSE
                AND e.dueDate >= :minDate
                AND e.dueDate <= :maxDate
            GROUP BY TYPE(e)
            """)
    Set<ExerciseTypeMetricsEntry> countExercisesWithEndDateBetweenGroupByExerciseType(@Param("minDate") ZonedDateTime minDate, @Param("maxDate") ZonedDateTime maxDate);

    /**
     * Return the number of students that are part of an exercise that will end between minDate and maxDate, grouped by exercise type.
     * Counts the distinct students per exercise type in one query.
     * If for one exercise type no exercise will end, the result WILL NOT contain an entry for that exercise type.
     *
     * @param minDate the minimum due date
     * @param maxDate the maximum due date
     * @return a set of ExerciseTypeMetricsEntries, one for each exercise type
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeMetricsEntry(
                TYPE(e),
                COUNT(DISTINCT ucr.user.id)
            )
            FROM Exercise e
                JOIN UserCourseRole ucr ON ucr.course.id = e.course.id AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
            WHERE e.course.testCourse = FALSE
                AND e.dueDate >= :minDate
                AND e.dueDate <= :maxDate
            GROUP BY TYPE(e)
            """)
    Set<ExerciseTypeMetricsEntry> countStudentsInExercisesWithDueDateBetweenGroupByExerciseType(@Param("minDate") ZonedDateTime minDate, @Param("maxDate") ZonedDateTime maxDate);

    /**
     * Return the distinct exercise types and their course ids for exercises with release dates in the given range.
     * This is used as the first step in an optimized two-query approach to count active students via UserCourseRole.
     *
     * @param minDate the minimum release date
     * @param maxDate the maximum release date
     * @return a set of ExerciseTypeCourseDTO containing exercise type and course id
     */
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeCourseDTO(TYPE(e), e.course.id)
            FROM Exercise e
            WHERE e.course.testCourse = FALSE
                AND e.releaseDate >= :minDate
                AND e.releaseDate <= :maxDate
            """)
    Set<ExerciseTypeCourseDTO> findExerciseTypesAndCourseIdsWithReleaseDateBetween(@Param("minDate") ZonedDateTime minDate, @Param("maxDate") ZonedDateTime maxDate);

    /**
     * Return the distinct exercise types and their course ids for exercises with due dates in the given range.
     * This is used as the first step in an optimized two-query approach to count active students via UserCourseRole.
     *
     * @param minDate the minimum due date
     * @param maxDate the maximum due date
     * @return a set of ExerciseTypeCourseDTO containing exercise type and course id
     */
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeCourseDTO(TYPE(e), e.course.id)
            FROM Exercise e
            WHERE e.course.testCourse = FALSE
                AND e.dueDate >= :minDate
                AND e.dueDate <= :maxDate
            """)
    Set<ExerciseTypeCourseDTO> findExerciseTypesAndCourseIdsWithDueDateBetween(@Param("minDate") ZonedDateTime minDate, @Param("maxDate") ZonedDateTime maxDate);

    /**
     * Return the number of exercises that will be released between minDate and maxDate, grouped by exercise type
     * If for one exercise type no exercise will be released, the result WILL NOT contain an entry for that exercise type.
     *
     * @param minDate the minimum release date
     * @param maxDate the maximum release date
     * @return a set of ExerciseTypeMetricsEntries, one for each exercise type
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeMetricsEntry(
                TYPE(e),
                COUNT(e.id)
            )
            FROM Exercise e
            WHERE e.course.testCourse = FALSE
                AND e.releaseDate >= :minDate
                AND e.releaseDate <= :maxDate
            GROUP BY TYPE(e)
            """)
    Set<ExerciseTypeMetricsEntry> countExercisesWithReleaseDateBetweenGroupByExerciseType(@Param("minDate") ZonedDateTime minDate, @Param("maxDate") ZonedDateTime maxDate);

    /**
     * Return the number of students that are part of an exercise that will be released between minDate and maxDate, grouped by exercise type.
     * If for one exercise type no exercise will be released, the result WILL NOT contain an entry for that exercise type.
     * NOTE: This query uses MEMBER OF which can be slow on large datasets. Consider caching results for metrics use cases.
     *
     * @param minDate the minimum release date
     * @param maxDate the maximum release date
     * @return a set of ExerciseTypeMetricsEntries, one for each exercise type
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeMetricsEntry(
                TYPE(e),
                COUNT(DISTINCT ucr.user.id)
            )
            FROM Exercise e
                JOIN UserCourseRole ucr ON ucr.course.id = e.course.id AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
            WHERE e.course.testCourse = FALSE
                AND e.releaseDate >= :minDate
                AND e.releaseDate <= :maxDate
            GROUP BY TYPE(e)
            """)
    Set<ExerciseTypeMetricsEntry> countStudentsInExercisesWithReleaseDateBetweenGroupByExerciseType(@Param("minDate") ZonedDateTime minDate,
            @Param("maxDate") ZonedDateTime maxDate);

    // TODO: we should not load so much data at the same time, consider revising this query
    // The plagiarism detection configuration only filters here, through a join from its own side; the caller reads the
    // configurations of the returned exercises with PlagiarismDetectionConfigRepository.attachTo, in one query.
    @Query("""
            SELECT e
            FROM Exercise e
                JOIN PlagiarismDetectionConfig c ON c.exercise = e
                LEFT JOIN FETCH e.studentParticipations p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
            WHERE e.dueDate >= :time
                AND c.continuousPlagiarismControlEnabled = TRUE
            """)
    Set<Exercise> findAllExercisesWithDueDateOnOrAfterAndContinuousPlagiarismControlEnabledIsTrue(@Param("time") ZonedDateTime time);

    @Query("""
            SELECT e
            FROM Exercise e
            WHERE e.course.testCourse = FALSE
                AND e.releaseDate >= :now
            ORDER BY e.dueDate ASC
            """)
    Set<Exercise> findAllExercisesWithCurrentOrUpcomingReleaseDate(@Param("now") ZonedDateTime now);

    @Query("""
            SELECT e
            FROM Exercise e
            WHERE e.course.testCourse = FALSE
                AND e.assessmentDueDate >= :now
            ORDER BY e.dueDate ASC
            """)
    Set<Exercise> findAllExercisesWithCurrentOrUpcomingAssessmentDueDate(@Param("now") ZonedDateTime now);

    /**
     * Select Exercise for Course ID WHERE there does exist an LtiResourceLaunch for the current user (-> user has started exercise once using LTI)
     *
     * @param courseId the id of the course
     * @param login    the login of the corresponding user
     * @return set of exercises
     */
    @Query("""
            SELECT e
            FROM Exercise e
            WHERE e.course.id = :courseId
                AND EXISTS (SELECT l FROM LtiResourceLaunch l WHERE e = l.exercise AND l.user.login = :login)
            """)
    Set<Exercise> findByCourseIdWhereLtiResourceLaunchExists(@Param("courseId") Long courseId, @Param("login") String login);

    @Query("""
            SELECT DISTINCT c
            FROM Exercise e
                JOIN e.categories c
            WHERE e.course.id = :courseId
            """)
    Set<String> findAllCategoryNames(@Param("courseId") Long courseId);

    @Query("""
            SELECT DISTINCT e
            FROM Exercise e
                LEFT JOIN FETCH e.studentParticipations
            WHERE e.id = :exerciseId
            """)
    Optional<Exercise> findByIdWithEagerParticipations(@Param("exerciseId") Long exerciseId);

    /**
     * Finds an exercise with participations, submissions, results, and feedbacks for a specific student.
     * Used for data export of non-programming exercises.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @return the exercise with the student's participations
     */
    @Query("""
            SELECT DISTINCT e
            FROM Exercise e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam ex
                LEFT JOIN FETCH ex.course
                LEFT JOIN FETCH e.studentParticipations p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks
            WHERE e.id = :exerciseId
                AND p.student.id = :studentId
            """)
    Optional<Exercise> findByIdWithStudentParticipationSubmissionsResultsAndFeedbacks(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    /**
     * Finds an exercise with participations, submissions, results, feedbacks, and test cases for a specific student.
     * Used for data export of programming exercises where test case information is needed.
     *
     * @param exerciseId the id of the exercise
     * @param studentId  the id of the student
     * @return the exercise with the student's participations including test cases
     */
    @Query("""
            SELECT DISTINCT e
            FROM Exercise e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam ex
                LEFT JOIN FETCH ex.course
                LEFT JOIN FETCH e.studentParticipations p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
            WHERE e.id = :exerciseId
                AND p.student.id = :studentId
            """)
    Optional<Exercise> findByIdWithStudentParticipationSubmissionsResultsFeedbacksAndTestCases(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    /**
     * Fetches an exercise by id with its exercise group, exam, and course relationships eagerly loaded.
     * This is used as a fallback when a student has no participation in the exercise.
     *
     * @param exerciseId the id of the exercise to fetch
     * @return the exercise with exercise group, exam, and course relationships loaded
     */
    @Query("""
            SELECT e
            FROM Exercise e
                LEFT JOIN FETCH e.exerciseGroup eg
                LEFT JOIN FETCH eg.exam ex
                LEFT JOIN FETCH ex.course
            WHERE e.id = :exerciseId
            """)
    Optional<Exercise> findByIdWithExerciseGroupExamAndCourse(@Param("exerciseId") long exerciseId);

    /**
     * Finds the id and title of an exercise directly assigned to the course.
     *
     * @param exerciseId the exercise id
     * @param courseId   the owning course id
     * @return the matching exercise's id and title
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseIdAndTitleDTO(
                exercise.id, exercise.title)
            FROM Exercise exercise
            WHERE exercise.id = :exerciseId
                AND exercise.course.id = :courseId
                AND exercise.exerciseGroup IS NULL
            """)
    Optional<ExerciseIdAndTitleDTO> findIdAndTitleByIdAndCourseId(@Param("exerciseId") long exerciseId, @Param("courseId") long courseId);

    @EntityGraph(type = LOAD, attributePaths = { "categories", "exerciseVariantGroup" })
    Optional<Exercise> findWithEagerCategoriesById(Long exerciseId);

    @Query("""
            SELECT DISTINCT e
            FROM Exercise e
                LEFT JOIN FETCH e.exampleSubmissions examplesub
                LEFT JOIN FETCH examplesub.submission exsub
                LEFT JOIN FETCH exsub.results
            WHERE e.id = :exerciseId
            """)
    Optional<Exercise> findByIdWithEagerExampleSubmissions(@Param("exerciseId") Long exerciseId);

    @Query("""
            SELECT DISTINCT e
            FROM Exercise e
                LEFT JOIN FETCH e.categories
                LEFT JOIN FETCH e.course
                LEFT JOIN FETCH e.submissionPolicy
                LEFT JOIN FETCH e.exerciseVariantGroup
            WHERE e.id = :exerciseId
            """)
    Optional<Exercise> findByIdWithDetailsForStudent(@Param("exerciseId") Long exerciseId);

    /**
     * @param courseId - course id of the exercises we want to fetch
     * @return all exercise-ids which belong to the course
     */
    @Query("""
            SELECT e.id
            FROM Exercise e
            WHERE e.course.id = :courseId
            """)
    Set<Long> findExerciseIdsByCourseId(@Param("courseId") Long courseId);

    /**
     * @param courseId - course id of the exercises we want to fetch
     * @return all exercise-ids which belong to the course and have manual assessment enabled, i.e. text, modeling, file upload and programming exercises with manual or
     *         semi-automatic assessment. Only programming exercises can be assessed fully automatically, all other non-quiz exercises always need a manual assessment.
     */
    @Query("""
            SELECT e.id
            FROM Exercise e
            WHERE e.course.id = :courseId
                AND TYPE(e) <> de.tum.cit.aet.artemis.quiz.domain.QuizExercise
                AND (TYPE(e) <> de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise
                    OR e.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC)
            """)
    Set<Long> findExerciseIdsWithManualAssessmentByCourseId(@Param("courseId") Long courseId);

    @EntityGraph(type = LOAD, attributePaths = { "studentParticipations", "studentParticipations.student", "studentParticipations.submissions" })
    Optional<Exercise> findWithEagerStudentParticipationsStudentAndSubmissionsById(Long exerciseId);

    /**
     * Returns the title of the exercise with the given id.
     *
     * @param exerciseId the id of the exercise
     * @return the name/title of the exercise or null if the exercise does not exist
     */
    @Query("""
            SELECT CASE WHEN exerciseGroup IS NOT NULL
                THEN exerciseGroup.title
                ELSE exercise.title
                END AS title
            FROM Exercise exercise
                LEFT JOIN exercise.exerciseGroup exerciseGroup
            WHERE exercise.id = :exerciseId
            """)
    String getExerciseTitle(@Param("exerciseId") Long exerciseId);

    /**
     * Fetches the number of student participations in the given exercise.
     * The {@code courseId} must be passed explicitly because for exam exercises {@code exercise.course} is {@code null}.
     *
     * @param exerciseId the id of the exercise to get the amount for
     * @param courseId   the id of the course the exercise belongs to (via direct course or via exam)
     * @return The number of student participations as <code>Long</code>
     */
    @Query("""
            SELECT COUNT(DISTINCT p.student.id)
            FROM Exercise e
                JOIN e.studentParticipations p
            WHERE e.id = :exerciseId
                AND EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user.id = p.student.id AND ucr.course.id = :courseId AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT)
            """)
    Long getStudentParticipationCountById(@Param("exerciseId") Long exerciseId, @Param("courseId") Long courseId);

    /**
     * Fetches the number of team participations in the given exercise
     *
     * @param exerciseId the id of the exercise to get the amount for
     * @return The number of participations as <code>Long</code>
     */
    @Query("""
            SELECT COUNT(DISTINCT p.team.id)
            FROM Exercise e
                JOIN e.studentParticipations p
            WHERE e.id = :exerciseId
            """)
    Long getTeamParticipationCountById(@Param("exerciseId") Long exerciseId);

    @NonNull
    default Exercise findWithCompetenciesByIdElseThrow(long exerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithCompetenciesById(exerciseId), exerciseId);
    }

    /**
     * Get one exercise by exerciseId with its categories and its team assignment config
     *
     * @param exerciseId the exerciseId of the entity
     * @return the entity
     */
    @NonNull
    default Exercise findByIdWithCategoriesElseThrow(Long exerciseId) {
        return getValueElseThrow(findWithEagerCategoriesById(exerciseId), exerciseId);
    }

    /**
     * Finds all exercises where the due date is today or in the future
     * (does not return exercises belonging to test courses).
     *
     * @return the exercises, ordered by due date
     */
    default List<UpcomingExerciseDTO> findAllExercisesWithCurrentOrUpcomingDueDate() {
        return findAllExercisesWithCurrentOrUpcomingDueDate(ZonedDateTime.now().truncatedTo(ChronoUnit.DAYS));
    }

    /**
     * Finds all exercises where the due date is yesterday, today or in the future and continuous plagiarism control is enabled
     * (does not return exercises belonging to test courses).
     *
     * @return set of exercises
     */
    default Set<Exercise> findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue() {
        var yesterday = ZonedDateTime.now().truncatedTo(ChronoUnit.DAYS).minusDays(1);
        return findAllExercisesWithDueDateOnOrAfterAndContinuousPlagiarismControlEnabledIsTrue(yesterday);
    }

    /**
     * Find exercise by exerciseId and load participations in this exercise.
     *
     * @param exerciseId the exerciseId of the exercise entity
     * @return the exercise entity
     */
    @NonNull
    default Exercise findByIdWithStudentParticipationsElseThrow(Long exerciseId) {
        return getValueElseThrow(findByIdWithEagerParticipations(exerciseId), exerciseId);
    }

    default Exercise findByIdWithEagerExampleSubmissionsElseThrow(Long exerciseId) {
        return getValueElseThrow(findByIdWithEagerExampleSubmissions(exerciseId), exerciseId);
    }

    /**
     * Activates or deactivates the possibility for tutors to assess within the correction round
     *
     * @param exercise - the exercise for which we want to toggle if the second correction round is enabled
     * @return the new state of the second correction
     */
    default boolean toggleSecondCorrection(Exercise exercise) {
        exercise.setSecondCorrectionEnabled(!exercise.getSecondCorrectionEnabled());
        return save(exercise).getSecondCorrectionEnabled();
    }

    /**
     * Finds all exercises stored in Artemis the user has participated in.
     * Currently only used for the data export
     *
     * @param userId the id of the user
     * @return a set of exercises the user has participated in with eager participations, submissions, results and feedbacks
     */
    // TODO: this query is way too big and complex, we MUST optimize it
    @Query("""
            SELECT e
            FROM Course c
                LEFT JOIN c.exercises e
                LEFT JOIN FETCH e.studentParticipations p
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students students
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
            WHERE p.student.id = :userId
                OR students.id = :userId
            """)
    Set<Exercise> getAllExercisesUserParticipatedInWithEagerParticipationsSubmissionsResultsFeedbacksTestCasesByUserId(@Param("userId") long userId);

    /**
     * Finds all exercises where grading feedback suggestions (Athena) are enabled via the course config and due date is after the given date.
     *
     * @param dueDate - filter by due date
     * @return Set of Exercises
     */
    @Query("""
            SELECT e
            FROM Exercise e
                LEFT JOIN e.course c
                LEFT JOIN CourseAthenaConfig ca ON ca.course = c
                LEFT JOIN e.exerciseGroup eg
                LEFT JOIN eg.exam exam
                LEFT JOIN exam.course ec
                LEFT JOIN CourseAthenaConfig eca ON eca.course = ec
            WHERE e.dueDate > :dueDate
                AND TYPE (e) IN (ModelingExercise, TextExercise, ProgrammingExercise)
                AND (
                    (c IS NOT NULL AND ca IS NOT NULL AND ca.gradingFeedbackEnabled = true)
                    OR (eg IS NOT NULL AND eca IS NOT NULL AND eca.gradingFeedbackEnabled = true)
                )
            """)
    Set<Exercise> findAllWithGradingFeedbackEnabledAndDueDateIsAfter(@Param("dueDate") ZonedDateTime dueDate);

    /**
     * Find all exercises where Athena grading feedback is enabled and due date is in the future.
     *
     * @return Set of Exercises
     */
    default Set<Exercise> findAllFeedbackSuggestionsEnabledExercisesWithFutureDueDate() {
        return findAllWithGradingFeedbackEnabledAndDueDateIsAfter(ZonedDateTime.now());
    }

    /**
     * Finds all Athena-schedulable exercises (i.e. exercise types for which due-date-triggered Athena scheduling is wired,
     * see {@code AthenaScheduleService}) belonging to the given course, either directly or via an exam, with a due date
     * after the given date. Used to refresh Athena due-date scheduling for every exercise of a course after its
     * course-level Athena grading feedback flag changes, regardless of whether the flag is currently enabled or disabled.
     *
     * @param courseId the id of the course
     * @param dueDate  filter by due date
     * @return Set of Exercises
     */
    @Query("""
            SELECT e
            FROM Exercise e
                LEFT JOIN e.course c
                LEFT JOIN e.exerciseGroup eg
                LEFT JOIN eg.exam exam
            WHERE e.dueDate > :dueDate
                AND TYPE (e) IN (TextExercise, ProgrammingExercise)
                AND (c.id = :courseId OR exam.course.id = :courseId)
            """)
    Set<Exercise> findAllAthenaSchedulableExercisesWithFutureDueDateByCourseId(@Param("courseId") long courseId, @Param("dueDate") ZonedDateTime dueDate);

    /**
     * Find all Athena-schedulable exercises of a course (direct or via an exam) with a due date in the future.
     *
     * @param courseId the id of the course
     * @return Set of Exercises
     */
    default Set<Exercise> findAllAthenaSchedulableExercisesWithFutureDueDateByCourseId(long courseId) {
        return findAllAthenaSchedulableExercisesWithFutureDueDateByCourseId(courseId, ZonedDateTime.now());
    }

    /**
     * For an explanation, see {@link ExamResource#getAllExercisesWithPotentialPlagiarismForExam(long, long)}
     *
     * @param examId the id of the exam for which we want to get all exercises with potential plagiarism
     * @return a set of exercises with potential plagiarism
     */
    @Query("""
            SELECT e
            FROM Exercise e
                LEFT JOIN e.exerciseGroup eg
            WHERE eg IS NOT NULL
                AND eg.exam.id = :examId
                AND TYPE (e) IN (ModelingExercise, TextExercise, ProgrammingExercise)
            """)
    Set<Exercise> findAllExercisesWithPotentialPlagiarismByExamId(@Param("examId") long examId);

    @Query("""
            SELECT count(e) > 0
            FROM Exercise e
            WHERE e.id = :exerciseId
                AND e.exerciseGroup IS NOT NULL
            """)
    boolean isExamExercise(@Param("exerciseId") long exerciseId);

    /**
     * Returns a mapping from exercise type to count for a given course id. Note that there are way fewer courses
     * than exercise, so loading the course and joining the course is way faster than vice versa.
     *
     * @param courseId the courseId to get the exerciseType->count mapping for
     * @return a list of mappings from exercise type to count
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeCountDTO(TYPE(e), COUNT(e))
            FROM Course c
                JOIN c.exercises e
            WHERE c.id = :courseId
                AND TYPE(e) IN (ModelingExercise, TextExercise, ProgrammingExercise, QuizExercise, FileUploadExercise)
            GROUP BY TYPE(e)
            """)
    List<ExerciseTypeCountDTO> countByCourseIdGroupedByType(@Param("courseId") long courseId);

    /**
     * Finds released course exercises with future due dates for the lecture PDF date picker.
     *
     * @param courseId the ID of the course
     * @param now      the instant used to check release and due dates
     * @return one row per category, including a row with a null category for uncategorized exercises
     */
    @Query("""
            SELECT e.id, TYPE(e), e.title, e.dueDate, category
            FROM Exercise e
                LEFT JOIN e.categories category
            WHERE e.course.id = :courseId
                AND e.dueDate IS NOT NULL
                AND e.dueDate > :now
                AND (e.releaseDate IS NULL OR e.releaseDate <= :now)
            """)
    List<ExerciseDueDateRowDTO> findDueDateRowsByCourseId(@Param("courseId") long courseId, @Param("now") ZonedDateTime now);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.calendar.dto.NonQuizExerciseCalendarEventDTO(
                exercise.id,
                CASE TYPE(exercise)
                    WHEN FileUploadExercise THEN de.tum.cit.aet.artemis.calendar.util.CalendarEventType.FILE_UPLOAD_EXERCISE
                    WHEN TextExercise THEN de.tum.cit.aet.artemis.calendar.util.CalendarEventType.TEXT_EXERCISE
                    WHEN ModelingExercise THEN de.tum.cit.aet.artemis.calendar.util.CalendarEventType.MODELING_EXERCISE
                    ELSE de.tum.cit.aet.artemis.calendar.util.CalendarEventType.PROGRAMMING_EXERCISE
                END,
                exercise.title,
                exercise.releaseDate,
                exercise.startDate,
                exercise.dueDate,
                exercise.assessmentDueDate
            )
            FROM Exercise exercise
            WHERE exercise.course.id = :courseId AND TYPE(exercise) IN (FileUploadExercise, TextExercise, ModelingExercise, ProgrammingExercise)
            """)
    Set<NonQuizExerciseCalendarEventDTO> getNonQuizExerciseCalendarEventsDTOsForCourseId(@Param("courseId") long courseId);

    default Set<ExerciseCourseScoreDTO> findCourseExerciseScoreInformationByCourseId(long courseId) {
        return findCourseExerciseScoreInformationByCourseId(courseId, true, ZonedDateTime.now());
    }

    @Query("""
            SELECT DISTINCT NEW de.tum.cit.aet.artemis.assessment.dto.ExerciseCourseScoreDTO(e.id, TYPE(e), e.includedInOverallScore, e.assessmentType, e.dueDate, e.assessmentDueDate, p.buildAndTestStudentSubmissionsAfterDueDate, e.maxPoints, e.bonusPoints, e.course.id, evg.id, evg.maxPoints)
            FROM Exercise e
                LEFT JOIN ProgrammingExercise p ON e.id = p.id
                LEFT JOIN e.exerciseVariantGroup evg
            WHERE e.course.id = :courseId
                AND (:includeUnreleased = TRUE OR e.releaseDate IS NULL OR e.releaseDate <= :now)
            """)
    Set<ExerciseCourseScoreDTO> findCourseExerciseScoreInformationByCourseId(@Param("courseId") long courseId, @Param("includeUnreleased") boolean includeUnreleased,
            @Param("now") ZonedDateTime now);

    /**
     * Fetches minimal exercise information needed for deletion/reset progress tracking.
     * This avoids loading full Exercise entities with all their associations.
     *
     * @param courseId the id of the course
     * @return a set of ExerciseDeletionInfoDTOs containing only id, title, and type
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionInfoDTO(
                e.id,
                e.title,
                CASE TYPE(e)
                    WHEN de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN de.tum.cit.aet.artemis.text.domain.TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN de.tum.cit.aet.artemis.modeling.domain.ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    WHEN de.tum.cit.aet.artemis.quiz.domain.QuizExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END
            )
            FROM Exercise e
            WHERE e.course.id = :courseId
            """)
    Set<ExerciseDeletionInfoDTO> findDeletionInfoByCourseId(@Param("courseId") long courseId);

    /**
     * Fetches the deletion summary statistics of an exercise that are counted together in a single query.
     * This includes participation count, build count (for programming exercises),
     * assessment count (for non-quiz exercises), and post/answer counts from the exercise channel.
     * The teams, submissions and results are counted with their own repositories.
     *
     * @param exerciseId the id of the exercise
     * @return an Optional containing the ExerciseDeletionCountsDTO, or empty if exercise not found
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionCountsDTO(
                (SELECT COUNT(p) FROM StudentParticipation p WHERE p.exercise.id = :exerciseId),
                (
                    SELECT COUNT(DISTINCT sp)
                    FROM StudentParticipation sp
                        JOIN sp.submissions s
                        JOIN s.results r
                        JOIN sp.exercise ex
                    WHERE ex.id = :exerciseId
                        AND sp.testRun = FALSE
                        AND r.assessor IS NOT NULL
                        AND r.rated = TRUE
                        AND s.submitted = TRUE
                        AND r.completionDate IS NOT NULL
                        AND (ex.dueDate IS NULL OR s.submissionDate <= ex.dueDate)
                ),
                (SELECT COUNT(cm) FROM Complaint cm WHERE cm.exerciseId = :exerciseId),
                (SELECT COUNT(pc) FROM PlagiarismComparison pc WHERE pc.plagiarismResult.exercise.id = :exerciseId),
                (SELECT COUNT(es) FROM ExampleSubmission es WHERE es.exercise.id = :exerciseId),
                (SELECT COUNT(b) FROM BuildJob b WHERE b.exerciseId = :exerciseId),
                (SELECT COUNT(post) FROM Post post WHERE post.conversation.id = c.id),
                (SELECT COUNT(a) FROM AnswerPost a JOIN a.post p WHERE p.conversation.id = c.id),
                (SELECT COUNT(cl) FROM CompetencyExerciseLink cl WHERE cl.exercise.id = :exerciseId),
                (SELECT COUNT(u) FROM ExerciseUnit u WHERE u.exercise.id = :exerciseId),
                (SELECT COUNT(se) FROM StudentExam se JOIN se.exercises sex WHERE sex.id = :exerciseId AND (se.testRun IS NULL OR se.testRun = FALSE))
            )
            FROM Exercise e
                LEFT JOIN Channel c ON c.exercise.id = e.id
            WHERE e.id = :exerciseId
            """)
    Optional<ExerciseDeletionCountsDTO> findDeletionCountsByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Returns pairs of (exerciseId, exerciseGroupId) for exam exercises matching the given IDs.
     * Used by global search to build the course-management routing URL for exam exercise results.
     *
     * @param ids the exercise IDs to look up
     * @return a list of DTOs containing exerciseId and exerciseGroupId
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseWithExerciseGroupIdDTO(e.id, e.exerciseGroup.id)
            FROM Exercise e
            WHERE e.id IN :ids AND e.exerciseGroup IS NOT NULL
            """)
    List<ExerciseWithExerciseGroupIdDTO> findExerciseAndGroupIdsByExerciseIds(@Param("ids") Collection<Long> ids);

    /**
     * Loads the given exercises with the associations needed to build their searchable representation eagerly fetched:
     * {@code course} for course exercises, and {@code exerciseGroup → exam → course} for exam exercises. This lets the
     * global search migration map them via {@code ExerciseSearchableEntityDTO.fromExercise} outside a Hibernate session
     * (open-session-in-view is disabled), without a per-exercise lazy load.
     *
     * @param exerciseIds the exercise IDs to load
     * @return the exercises that exist, with their course and exam eagerly loaded
     */
    @Query("""
            SELECT exercise
            FROM Exercise exercise
                LEFT JOIN FETCH exercise.course
                LEFT JOIN FETCH exercise.exerciseGroup exerciseGroup
                LEFT JOIN FETCH exerciseGroup.exam exam
                LEFT JOIN FETCH exam.course
            WHERE exercise.id IN :exerciseIds
            """)
    List<Exercise> findAllForSearchMigrationWithCourseAndExam(@Param("exerciseIds") Collection<Long> exerciseIds);

    @EntityGraph(type = LOAD, attributePaths = { "exerciseGroup.exam.course" })
    List<Exercise> findForExamPreparationByIdIn(Set<Long> exerciseIds);
}
