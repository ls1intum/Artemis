package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.LockModeType;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.account.domain.Organization;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.admin.dto.StatisticsEntry;
import de.tum.cit.aet.artemis.communication.domain.FaqState;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.core.util.StringUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.dto.ActiveCourseDTO;
import de.tum.cit.aet.artemis.course.dto.CourseContentAvailabilityDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForArchiveDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForOverviewDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForRoleAssignmentDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForSearchFilterDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRequestInstructorCourseRowDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Spring Data JPA repository for the Course entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseRepository extends ArtemisJpaRepository<Course, Long>, JpaSpecificationExecutor<Course>, CourseDefaultConfigurationsRepository {

    /**
     * Records a completed archive without merging the course snapshot loaded before the export.
     *
     * @param courseId    the ID of the archived course
     * @param archivePath the file name of the completed archive
     * @return the number of updated rows, zero if the course disappeared during export
     */
    @Transactional // ok because of update
    @Modifying
    @Query("""
            UPDATE Course c
            SET c.courseArchivePath = :archivePath
            WHERE c.id = :courseId
            """)
    int updateCourseArchivePath(@Param("courseId") long courseId, @Param("archivePath") String archivePath);

    boolean existsByMainCourseId(long mainCourseId);

    @Query("""
            SELECT c.seriesId
            FROM Course c
            WHERE c.id = :courseId
            """)
    Optional<Long> findSeriesIdByCourseId(@Param("courseId") long courseId);

    @Transactional // ok because of update
    @Modifying
    @Query("""
            UPDATE Course c
            SET c.seriesId = :seriesId
            WHERE c.id = :courseId
            """)
    void updateSeriesId(@Param("courseId") long courseId, @Param("seriesId") Long seriesId);

    @Transactional // ok because of update
    @Modifying
    @Query("""
            UPDATE Course c
            SET c.mainCourseId = :mainCourseId
            WHERE c.id = :courseId
            """)
    void updateMainCourseId(@Param("courseId") long courseId, @Param("mainCourseId") Long mainCourseId);

    Optional<Course> findFirstBySeriesIdAndStartDateBeforeAndIdNotOrderByStartDateDescIdDesc(long seriesId, ZonedDateTime startDate, long excludedCourseId);

    /**
     * Finds the previous instance of a course: the course of the same series with the latest start date before the given one.
     * The previous instance is derived and never stored, so a deleted or relinked course cannot leave a broken chain.
     *
     * @param seriesId         the series of the course
     * @param startDate        the start date of the course whose previous instance is wanted
     * @param excludedCourseId the course itself
     * @return the previous instance, empty for the first course of the series
     */
    default Optional<Course> findPreviousInstance(long seriesId, ZonedDateTime startDate, long excludedCourseId) {
        return findFirstBySeriesIdAndStartDateBeforeAndIdNotOrderByStartDateDescIdDesc(seriesId, startDate, excludedCourseId);
    }

    /**
     * Stores a course and initializes its permanent configuration rows on first creation, including rows of disabled
     * optional modules. Later edits only update the course. Every configuration owns the key to its course and is inserted
     * after the course exists.
     * <p>
     * There is deliberately no transaction around the statements: each one commits on its own, so no lock is held across
     * them. If one of the inserts fails, the exception reaches the caller and the course stays without the settings that
     * were not inserted yet, and without the settings the request asked for. The next save through this method repairs the
     * missing rows with their defaults (see {@link #ensureDefaultConfigurations(long)}); creating the course again is
     * refused until then, because its short name is taken.
     *
     * @param course the course to store
     * @return the stored course
     */
    default Course saveWithDefaultConfigurations(Course course) {
        boolean newCourse = course.getId() == null;
        Course saved = save(course);
        ensureDefaultConfigurations(saved.getId());
        if (newCourse) {
            applyRequestedConfigurations(course, saved.getId());
        }
        return saved;
    }

    /**
     * Locks the row of a course until the end of the transaction, the same lock {@link CourseSeriesRepository#lockCoursesInOrder(Collection)} takes before a course joins a
     * series.
     *
     * @param courseId the course to lock
     * @return the id of the locked course, empty if there is no such course
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c.id
            FROM Course c
            WHERE c.id = :courseId
            """)
    Optional<Long> lockCourseById(@Param("courseId") long courseId);

    /**
     * Stores the settings of a course without losing a link to a series that was made after the course was read. The series is written only by the statements
     * that link courses, never from the course that is read for the settings form, so the course is locked like a join locks it, the series it has now is read, and that one is
     * stored. A course that turned into a test course in the meantime is not stored while it is in a series, because a test course is in no series, nor while a test
     * course is linked to it, because a test course is never the main course of another one. That link is made under the same lock, see {@link #linkToMainCourse}.
     *
     * @param wasTestCourse whether the course was a test course before applying these settings
     * @param course        the course with the new settings
     * @return the stored course
     * @throws BadRequestAlertException if the course is a test course and is in a series by now, or if it becomes a test course and has test courses by now
     */
    @Transactional // ok because the course is locked, its series read and the settings stored together
    default Course saveKeepingSeries(Course course, boolean wasTestCourse) {
        lockCourseById(course.getId());
        Long currentSeriesId = findSeriesIdByCourseId(course.getId()).orElse(null);
        if (course.isTestCourse() && currentSeriesId != null) {
            throw new BadRequestAlertException("A course in a series cannot become a test course. Remove it from the series first.", Course.ENTITY_NAME, "courseLinkInSeries");
        }
        if (!wasTestCourse && course.isTestCourse() && existsByMainCourseId(course.getId())) {
            throw new BadRequestAlertException("A course that has test courses cannot become a test course itself", Course.ENTITY_NAME, "courseLinkHasTestCourses");
        }
        if (wasTestCourse && !course.isTestCourse()) {
            updateMainCourseId(course.getId(), null);
            course.setMainCourseId(null);
        }
        course.setSeriesId(currentSeriesId);
        return save(course);
    }

    /**
     * Locks a course like {@link #lockCourseById} and reads whether it is a test course.
     *
     * @param courseId the course to lock
     * @return whether the locked course is a test course, empty if there is no such course
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c.testCourse
            FROM Course c
            WHERE c.id = :courseId
            """)
    Optional<Boolean> lockCourseAndFindTestCourseById(@Param("courseId") long courseId);

    /**
     * Links a test course to the course it exists for. The main course is locked like {@link #saveKeepingSeries} locks it, and whether it is a test course is read under
     * that lock, so the link is not made to a course that a settings save turned into a test course meanwhile, and a later save of that kind sees the link.
     *
     * @param testCourseId the test course
     * @param mainCourseId the course the test course exists for
     * @throws BadRequestAlertException with the key {@code courseLinkMainCourseIsTestCourse} if the main course is a test course by now
     * @throws EntityNotFoundException  if the main course no longer exists
     */
    @Transactional // ok because the main course is locked, its test course flag read and the link stored together
    default void linkToMainCourse(long testCourseId, long mainCourseId) {
        boolean mainCourseIsTestCourse = lockCourseAndFindTestCourseById(mainCourseId).orElseThrow(() -> new EntityNotFoundException("Course", mainCourseId));
        if (mainCourseIsTestCourse) {
            throw new BadRequestAlertException("A test course cannot be the main course of another test course", Course.ENTITY_NAME, "courseLinkMainCourseIsTestCourse");
        }
        updateMainCourseId(testCourseId, mainCourseId);
    }

    /**
     * Stores new courses that belong together, so that either all of them exist afterwards or none of them. This is the one
     * exception to the rule of {@link #saveWithDefaultConfigurations(Course)} that each statement commits on its own: when the
     * insert of a later course fails, for example because its short name was taken in the meantime, the earlier courses must
     * not stay behind, as the next attempt would then be refused because of their short names. The transaction covers only the
     * storing of the courses; what the caller does afterwards, such as creating the default channels, is not part of it.
     *
     * @param courses the new courses to store, each with its configurations
     * @return the stored courses in the order of the given courses
     */
    @Transactional // ok because the courses must be stored together
    default List<Course> saveAllWithDefaultConfigurations(List<Course> courses) {
        return courses.stream().map(this::saveWithDefaultConfigurations).toList();
    }

    /**
     * Checks for existing teaching material, including unpublished items, without loading course collections.
     *
     * @param courseId the course to inspect
     * @return whether the instructor has already added teaching material
     */
    @Query("""
            SELECT CASE WHEN EXISTS (SELECT 1 FROM Exercise e WHERE e.course.id = :courseId)
                OR EXISTS (SELECT 1 FROM Lecture l WHERE l.course.id = :courseId)
                OR EXISTS (SELECT 1 FROM Exam exam WHERE exam.course.id = :courseId)
                OR EXISTS (SELECT 1 FROM CourseCompetency cc WHERE cc.course.id = :courseId)
                OR EXISTS (SELECT 1 FROM TutorialGroup tg WHERE tg.course.id = :courseId)
                OR EXISTS (SELECT 1 FROM Faq f WHERE f.course.id = :courseId)
                THEN TRUE ELSE FALSE END
            """)
    boolean hasTeachingMaterial(@Param("courseId") long courseId);

    /**
     * Answers in one query whether a course has lectures, competencies, tutorial groups, accepted FAQs, quiz questions
     * available for practice, an exam already visible to the user, and student Smart Quizzes enabled.
     * <p>
     * These six used to be six separate round trips, one per feature module, issued on every course entry to build the
     * sidebar. The schema is shared regardless of which modules are enabled, so a single course-side query can answer
     * all of them; a disabled module simply has no rows. Module enablement is still applied on top in
     * {@code CourseAvailableTabsService}, so a disabled module hides its tab even when rows exist.
     * <p>
     * Each branch below is an independent existence check against an indexed {@code course_id} (plus one join for quiz
     * questions and the user-scoped predicate for exams), so the planner satisfies them with index seeks and folding
     * them together measured faster than issuing them separately rather than slower.
     * <p>
     * Iris enablement is deliberately not folded in: its flag lives inside a JSON column and the answer for a course
     * without a settings row comes from {@code IrisCourseSettings.defaultSettings()} in Java, so expressing it here
     * would need database-specific JSON extraction and would duplicate that default. It is a primary-key lookup anyway.
     *
     * @param courseId      the course to inspect
     * @param userId        the user asking, for the user-scoped exam visibility check
     * @param acceptedState the FAQ state that counts as visible to students
     * @param now           the current time, used for quiz due dates and exam visibility
     * @return which kinds of content the course has
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseContentAvailabilityDTO(
                CASE WHEN EXISTS (SELECT 1 FROM Lecture l WHERE l.course.id = :courseId) THEN TRUE ELSE FALSE END,
                CASE WHEN EXISTS (SELECT 1 FROM CourseCompetency cc WHERE cc.course.id = :courseId) THEN TRUE ELSE FALSE END,
                CASE WHEN EXISTS (SELECT 1 FROM TutorialGroup tg WHERE tg.course.id = :courseId) THEN TRUE ELSE FALSE END,
                CASE WHEN EXISTS (SELECT 1 FROM Faq f WHERE f.course.id = :courseId AND f.faqState = :acceptedState) THEN TRUE ELSE FALSE END,
                CASE WHEN EXISTS (SELECT 1 FROM QuizQuestion q WHERE q.exercise.course.id = :courseId AND q.exercise.dueDate IS NOT NULL AND q.exercise.dueDate < :now)
                    THEN TRUE ELSE FALSE END,
                CASE WHEN EXISTS (
                    SELECT 1 FROM Exam e
                    WHERE e.course.id = :courseId
                        AND e.visibleDate <= :now
                        AND (
                            e.examMode <> de.tum.cit.aet.artemis.exam.domain.ExamMode.REAL
                            OR EXISTS (SELECT 1 FROM ExamUser eu WHERE eu.exam = e AND eu.user.id = :userId)
                            OR EXISTS (SELECT 1 FROM UserCourseRole ucr WHERE ucr.user.id = :userId AND ucr.course.id = :courseId AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT, de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR, de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR))
                        )
                ) THEN TRUE ELSE FALSE END,
                CASE WHEN EXISTS (SELECT 1 FROM HyperionCourseSettingsEntity h WHERE h.courseId = :courseId AND h.studentPracticeEnabled = TRUE) THEN TRUE ELSE FALSE END
            )
            FROM Course c
            WHERE c.id = :courseId
            """)
    CourseContentAvailabilityDTO findContentAvailability(@Param("courseId") long courseId, @Param("userId") long userId, @Param("acceptedState") FaqState acceptedState,
            @Param("now") ZonedDateTime now);

    @Query("""
            SELECT COUNT(c) > 0
            FROM Course c
            WHERE c.id = :courseId
                AND c.courseInformationSharingConfiguration IN :values
            """)
    boolean informationSharingConfigurationIsOneOf(@Param("courseId") long courseId, @Param("values") Set<CourseInformationSharingConfiguration> values);

    @Query("""
            SELECT c
            FROM Course c
            WHERE c.startDate <= :now
                AND c.endDate >= :now
            """)
    List<Course> findAllActive(@Param("now") ZonedDateTime now);

    /**
     * Finds all courses that ended before the given date. Used by the data-privacy retention cleanup to determine which
     * old courses are due for a student-data reset. The course configuration is not part of the result: the cleanup
     * attaches it with {@code CourseConfigurationRepository.attachTo}, in one query for all of them.
     *
     * @param endDateBefore only courses whose end date is non-null and strictly before this are returned
     * @return the matching courses
     */
    @Query("""
            SELECT c
            FROM Course c
            WHERE c.endDate IS NOT NULL
                AND c.endDate < :endDateBefore
            """)
    List<Course> findAllByEndDateBefore(@Param("endDateBefore") ZonedDateTime endDateBefore);

    /**
     * Finds all courses whose data-privacy reset warning has already been sent (i.e. their configuration has a non-null
     * reset warning date) and that have not been reset yet. Used by the retention cleanup to determine which warned
     * courses are past the grace period and due for a student-data reset. The configuration is not part of the result:
     * the cleanup attaches it with {@code CourseConfigurationRepository.attachTo}.
     *
     * @return the matching courses
     */
    @Query("""
            SELECT c
            FROM Course c
                JOIN CourseConfiguration cc ON cc.course = c
            WHERE cc.resetWarningSentDate IS NOT NULL
                AND cc.studentDataResetDate IS NULL
            """)
    List<Course> findAllWithResetWarningSent();

    /**
     * Returns the active courses in which the given user holds any role. For an active course (already started, not yet
     * finished) holding any role is exactly the course visibility condition for a non-admin, so this lets the
     * dashboard/dropdown load only the user's own courses via an indexed join instead of loading all active courses and
     * filtering them in memory.
     *
     * @param userId the id of the user
     * @param now    the current time used to determine whether a course is active
     * @return the list of active courses the (non-admin) user can see
     */
    @Query("""
            SELECT DISTINCT c
            FROM Course c
                JOIN UserCourseRole ucr ON ucr.course = c AND ucr.user.id = :userId
            WHERE c.startDate <= :now
                AND c.endDate >= :now
            """)
    List<Course> findAllActiveWhereUserHasAnyRole(@Param("userId") long userId, @Param("now") ZonedDateTime now);

    /**
     * Returns all courses for the consolidated course dashboard. Active courses are included for every enrolled role;
     * courses that have not started yet are included only when the user has a management role.
     *
     * @param userId the id of the user
     * @param now    the current time used to determine whether a course is active or has ended
     * @return the courses visible to the user on the consolidated dashboard
     */
    @Query("""
            SELECT DISTINCT c
            FROM Course c
                JOIN UserCourseRole ucr ON ucr.course = c AND ucr.user.id = :userId
            WHERE c.endDate >= :now
                AND (
                    c.startDate <= :now
                    OR ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                                    de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                    de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                )
            """)
    List<Course> findAllForDashboardWhereUserHasAnyRole(@Param("userId") long userId, @Param("now") ZonedDateTime now);

    /**
     * Returns the active courses with learning paths enabled in which the given user holds any role. Equivalent to
     * {@link #findAllActiveWhereUserHasAnyRole} with the additional {@code learningPathsEnabled} filter, so callers
     * that need learning-path courses for a specific user avoid loading all such courses and filtering in memory.
     *
     * @param userId the id of the user
     * @param now    the current time used to determine whether a course is active
     * @return the list of active learning-path courses the (non-admin) user can see
     */
    @Query("""
            SELECT DISTINCT c
            FROM Course c
                JOIN UserCourseRole ucr ON ucr.course = c AND ucr.user.id = :userId
            WHERE c.startDate <= :now
                AND c.endDate >= :now
                AND c.learningPathsEnabled = TRUE
            """)
    List<Course> findAllActiveWhereUserHasAnyRoleAndLearningPathsEnabled(@Param("userId") long userId, @Param("now") ZonedDateTime now);

    @Query("""
            SELECT DISTINCT c
            FROM Course c
            WHERE c.startDate <= :now
                AND c.endDate >= :now
                AND c.learningPathsEnabled=true
            """)
    List<Course> findAllActiveForUserAndLearningPathsEnabled(@Param("now") ZonedDateTime now);

    /**
     * Returns all active non-test courses with the count of enrolled students in each.
     *
     * @param now the current time used to determine whether a course is active
     * @return a set of active course DTOs including the student count per course
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.ActiveCourseDTO(c.id, c.title, c.shortName, c.semester, COUNT(DISTINCT ucr.user.id))
            FROM Course c
                LEFT JOIN c.courseRoles ucr ON ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                AND ucr.user.deleted = FALSE
            WHERE c.startDate <= :now
                AND c.endDate >= :now
                AND c.testCourse = FALSE
            GROUP BY c.id, c.title, c.shortName, c.semester
            """)
    Set<ActiveCourseDTO> findAllActiveWithoutTestCourses(@Param("now") ZonedDateTime now);

    @Query("""
            SELECT DISTINCT c
            FROM Course c
                LEFT JOIN FETCH c.organizations organizations
                LEFT JOIN FETCH c.prerequisites prerequisites
            WHERE c.enrollmentEnabled = TRUE
                AND c.enrollmentStartDate <= :now
                AND c.enrollmentEndDate >= :now
            """)
    List<Course> findAllEnrollmentActiveWithOrganizationsAndPrerequisites(@Param("now") ZonedDateTime now);

    // The variant group is LAZY on Exercise, so it must be loaded explicitly here: the exercise management view and the
    // instructor scores page both read it off this response, and an unloaded proxy would serialize as null.
    @EntityGraph(type = LOAD, attributePaths = { "exercises", "exercises.categories", "exercises.exerciseVariantGroup" })
    Course findWithEagerExercisesById(long courseId);

    @EntityGraph(type = LOAD, attributePaths = { "competencies", "prerequisites" })
    Optional<Course> findWithEagerCompetenciesAndPrerequisitesById(long courseId);

    @EntityGraph(type = LOAD, attributePaths = { "lectures" })
    Optional<Course> findWithEagerLecturesById(long courseId);

    /**
     * Returns an optional course by id with eagerly loaded exercises, lectures and attachments. The plagiarism detection and team assignment configurations are not part of the
     * course or its exercises; a caller that reports them reads them through their repositories.
     *
     * @param courseId The id of the course to find
     * @return the populated course or an empty optional if no course was found
     */
    @EntityGraph(type = LOAD, attributePaths = { "exercises.exerciseVariantGroup", "lectures" })
    Optional<Course> findWithEagerExercisesAndExerciseDetailsAndLecturesById(long courseId);

    @EntityGraph(type = LOAD, attributePaths = { "organizations", "competencies", "prerequisites" })
    Optional<Course> findForUpdateById(long courseId);

    @Query("""
            SELECT course
            FROM Course course
                LEFT JOIN FETCH course.organizations organizations
                LEFT JOIN FETCH course.prerequisites prerequisites
            WHERE course.id = :courseId
            """)
    Optional<Course> findSingleWithOrganizationsAndPrerequisites(@Param("courseId") long courseId);

    @Query("""
            SELECT course
            FROM Course course
                LEFT JOIN FETCH course.organizations
            WHERE course.id = :courseId
            """)
    Optional<Course> findWithEagerOrganizations(@Param("courseId") long courseId);

    @Query("""
            SELECT course
            FROM Course course
                JOIN course.organizations organization
            WHERE organization.id = :organizationId
            """)
    Set<Course> findAllByOrganizationId(@Param("organizationId") Long organizationId);

    @Query("""
            SELECT course
            FROM Course course
                LEFT JOIN FETCH course.organizations
                LEFT JOIN FETCH course.competencies
                LEFT JOIN FETCH course.prerequisites
                LEFT JOIN FETCH course.learningPaths
            WHERE course.id = :courseId
            """)
    Optional<Course> findWithEagerOrganizationsAndCompetenciesAndPrerequisitesAndLearningPaths(@Param("courseId") long courseId);

    /**
     * Fetches the online courses of an LTI platform. The configuration holds the key to its course, so the query starts
     * from it; every course returned belongs to the platform with the given registration id.
     *
     * @param registrationId The LTI platform's registration ID.
     * @return Set of courses.
     */
    @Query("""
            SELECT course
            FROM OnlineCourseConfiguration onlineCourseConfiguration
                JOIN onlineCourseConfiguration.course course
            WHERE course.onlineCourse = TRUE
                AND onlineCourseConfiguration.ltiPlatformConfiguration.registrationId = :registrationId
            """)
    Set<Course> findOnlineCoursesWithRegistrationId(@Param("registrationId") String registrationId);

    List<Course> findAllByShortName(String shortName);

    boolean existsByShortNameIgnoreCase(String shortName);

    /**
     * Returns the title of the course with the given id.
     *
     * @param courseId the id of the course
     * @return the name/title of the course or null if the course does not exist
     */
    @Query("""
            SELECT c.title
            FROM Course c
            WHERE c.id = :courseId
            """)
    String getCourseTitle(@Param("courseId") long courseId);

    /**
     * Returns the course icon path of the course with the given id.
     *
     * @param courseId the id of the course
     * @return the course icon path or null if the course does not exist or has no icon
     */
    @Query("""
            SELECT c.courseIcon
            FROM Course c
            WHERE c.id = :courseId
            """)
    String getCourseIconById(@Param("courseId") long courseId);

    /**
     * Returns all courses with quiz exercises for which the user has at least editor access.
     *
     * @param userId the id of the user
     * @return a list of courses with quiz exercises where the user is an editor or instructor
     */
    @Query("""
            SELECT DISTINCT c
            FROM Course c
                LEFT JOIN FETCH c.exercises e
            WHERE TYPE(e) = QuizExercise
                AND EXISTS (
                    SELECT ucr FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                    AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                     de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                )
            """)
    List<Course> getCoursesWithQuizExercisesForWhichUserHasAtLeastEditorAccess(@Param("userId") Long userId);

    @Query("""
            SELECT DISTINCT c
            FROM Course c
                LEFT JOIN FETCH c.exercises e
            WHERE TYPE(e) = QuizExercise
            """)
    List<Course> findAllWithQuizExercisesWithEagerExercises();

    /**
     * Get active students in the timeframe from startDate to endDate for the exerciseIds
     * <p>
     * Keyed on the participating student's id rather than their login: the consumer only needs a stable key to count
     * each student once per week, and the login would require joining {@code jhi_user} for every submission in the
     * window, which measurably costs more than counting on the id alone.
     * That join was also what excluded team participations, which have no student, so they are excluded explicitly
     * now.
     *
     * @param exerciseIds exerciseIds from all exercises to get the statistics for
     * @param startDate   the starting date of the query
     * @param endDate     the end date for the query
     * @return one entry per day and active student, holding the day and the student's id as the deduplication key
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.admin.dto.StatisticsEntry(
                SUBSTRING(CAST(s.submissionDate AS string), 1, 10),
                CAST(p.student.id AS string)
            )
            FROM StudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.id IN :exerciseIds
                AND s.submissionDate >= :startDate
                AND s.submissionDate <= :endDate
                AND p.student.id IS NOT NULL
            GROUP BY SUBSTRING(CAST(s.submissionDate AS string), 1, 10), p.student.id
            """)
    List<StatisticsEntry> getActiveStudents(@Param("exerciseIds") Set<Long> exerciseIds, @Param("startDate") ZonedDateTime startDate, @Param("endDate") ZonedDateTime endDate);

    /**
     * Get all courses that are not ended yet.
     *
     * @param now the current time
     * @return a list of courses that are not ended yet
     */
    @Query("""
            SELECT c
            FROM Course c
            WHERE c.endDate >= :now
            """)
    List<Course> findAllNotEnded(@Param("now") ZonedDateTime now);

    /**
     * Get all courses where the user has a management role (TA, editor, or instructor).
     *
     * @param userId the id of the user
     * @return a list of courses where the user has a management role
     */
    @Query("""
            SELECT c
            FROM Course c
            WHERE EXISTS (
                SELECT ucr FROM UserCourseRole ucr
                WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                                 de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                 de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
            )
            """)
    List<Course> findAllCoursesByManagementRole(@Param("userId") Long userId);

    /**
     * Get all courses that are not ended yet where the user has a management role (TA, editor, or instructor).
     *
     * @param now    the current time
     * @param userId the id of the user
     * @return a list of active courses where the user has a management role
     */
    @Query("""
            SELECT c
            FROM Course c
            WHERE c.endDate >= :now
                AND EXISTS (
                    SELECT ucr FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                    AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                                 de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                 de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
            )
            """)
    List<Course> findAllNotEndedCoursesByManagementRole(@Param("now") ZonedDateTime now, @Param("userId") Long userId);

    /**
     * Counts the number of members of a course across all roles.
     * Users with multiple roles in the same course are counted once.
     *
     * @param courseId id of the course to count the members for
     * @return number of users in the course
     */
    @Query("""
            SELECT COUNT(DISTINCT ucr.user.id)
            FROM UserCourseRole ucr
            WHERE ucr.course.id = :courseId
            """)
    Integer countCourseMembers(@Param("courseId") long courseId);

    /**
     * Query which fetches all courses for which the user is editor or instructor and matching the search criteria. Courses that are related to the target course
     * come first: the previous instance, then the other courses of its series, then its test courses or its main course. The sort of the page applies within these
     * groups. Pass null for the ids of a course that has no such relation.
     *
     * @param partialTitle     title search term
     * @param userId           the id of the user
     * @param targetCourseId   the course the material is imported into, which is left out, or null if it is not known
     * @param previousCourseId the previous instance of the target course
     * @param seriesId         the series of the target course
     * @param mainCourseId     the main course of the target course if it is a test course
     * @param pageable         Pageable
     * @return Page with course results
     */
    @Query(value = """
            SELECT c
            FROM Course c
            WHERE (LOWER(c.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%'))
                AND c.id <> COALESCE(:targetCourseId, 0L)
                AND EXISTS (
                    SELECT ucr FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                    AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                     de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                )
            ORDER BY
                CASE
                    WHEN c.id = :previousCourseId THEN 0
                    WHEN c.seriesId = :seriesId THEN 1
                    WHEN c.mainCourseId = :targetCourseId OR c.id = :mainCourseId THEN 2
                    ELSE 3
                END ASC
            """, countQuery = """
            SELECT COUNT(c)
            FROM Course c
            WHERE (LOWER(c.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%'))
                AND c.id <> COALESCE(:targetCourseId, 0L)
                AND EXISTS (
                    SELECT ucr FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                    AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                     de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                )
            """)
    Page<Course> findByTitleInCoursesWhereInstructorOrEditor(@Param("partialTitle") String partialTitle, @Param("userId") Long userId, @Param("targetCourseId") Long targetCourseId,
            @Param("previousCourseId") Long previousCourseId, @Param("seriesId") Long seriesId, @Param("mainCourseId") Long mainCourseId, Pageable pageable);

    /**
     * Searches all courses by a part of their title, for an administrator. Courses that are related to the target course come first: the previous instance, then
     * the other courses of its series, then its test courses or its main course. The sort of the page applies within these groups. Pass null for the ids of
     * a course that has no such relation.
     *
     * @param partialTitle     the text to look for in the title
     * @param targetCourseId   the course the material is imported into, which is left out, or null if it is not known
     * @param previousCourseId the previous instance of the target course
     * @param seriesId         the series of the target course
     * @param mainCourseId     the main course of the target course if it is a test course
     * @param pageable         the page
     * @return the matching courses of the requested page
     */
    @Query(value = """
            SELECT c
            FROM Course c
            WHERE LOWER(c.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%')
                AND c.id <> COALESCE(:targetCourseId, 0L)
            ORDER BY
                CASE
                    WHEN c.id = :previousCourseId THEN 0
                    WHEN c.seriesId = :seriesId THEN 1
                    WHEN c.mainCourseId = :targetCourseId OR c.id = :mainCourseId THEN 2
                    ELSE 3
                END ASC
            """, countQuery = """
            SELECT COUNT(c)
            FROM Course c
            WHERE LOWER(c.title) LIKE CONCAT('%', LOWER(CAST(:partialTitle AS string)), '%')
                AND c.id <> COALESCE(:targetCourseId, 0L)
            """)
    Page<Course> findByTitleRankedForImport(@Param("partialTitle") String partialTitle, @Param("targetCourseId") Long targetCourseId,
            @Param("previousCourseId") Long previousCourseId, @Param("seriesId") Long seriesId, @Param("mainCourseId") Long mainCourseId, Pageable pageable);

    /**
     * Searches all courses by a part of their title or short name, ignoring case. A blank term finds nothing. The wildcards of the term are matched literally.
     * Courses whose short name equals the term come first, then those whose short name starts with it, then the others; within each group the most recently started
     * course comes first. Selects the minimal DTO directly, so no course entity is loaded.
     *
     * @param searchTerm the text to look for in the title and the short name
     * @param pageable   the page to return, without a sort order, because the order is part of the search
     * @return the matching courses of the requested page
     */
    default List<CourseForRoleAssignmentDTO> searchForRoleAssignment(String searchTerm, Pageable pageable) {
        if (!StringUtils.hasText(searchTerm)) {
            return List.of();
        }
        return searchByEscapedTermForRoleAssignment(StringUtil.escapeForLikeLowerCase(searchTerm), searchTerm.trim().toLowerCase(Locale.ROOT), pageable);
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseForRoleAssignmentDTO(c.id, c.title, c.shortName, c.semester)
            FROM Course c
            WHERE LOWER(c.title) LIKE CONCAT('%', :escapedTerm, '%') ESCAPE '\\'
                OR LOWER(c.shortName) LIKE CONCAT('%', :escapedTerm, '%') ESCAPE '\\'
            ORDER BY
                CASE
                    WHEN LOWER(c.shortName) = :exactTerm THEN 0
                    WHEN LOWER(c.shortName) LIKE CONCAT(:escapedTerm, '%') ESCAPE '\\' THEN 1
                    ELSE 2
                END ASC,
                CASE WHEN c.startDate IS NULL THEN 1 ELSE 0 END ASC,
                c.startDate DESC,
                c.id DESC
            """)
    List<CourseForRoleAssignmentDTO> searchByEscapedTermForRoleAssignment(@Param("escapedTerm") String escapedTerm, @Param("exactTerm") String exactTerm, Pageable pageable);

    default Course findByIdWithEagerExercisesElseThrow(long courseId) throws EntityNotFoundException {
        return getValueElseThrow(Optional.ofNullable(findWithEagerExercisesById(courseId)), courseId);
    }

    @NonNull
    default Course findWithEagerOrganizationsElseThrow(long courseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithEagerOrganizations(courseId), courseId);
    }

    @NonNull
    default Course findWithEagerOrganizationsAndCompetenciesAndPrerequisitesAndLearningPathsElseThrow(long courseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithEagerOrganizationsAndCompetenciesAndPrerequisitesAndLearningPaths(courseId), courseId);
    }

    /**
     * filters the passed exercises for the relevant ones that need to be manually assessed. This excludes quizzes and automatic programming exercises
     *
     * @param exercises all exercises (e.g. of a course or exercise group) that should be filtered
     * @return the filtered and relevant exercises for manual assessment
     */
    default Set<Exercise> filterInterestingExercisesForAssessmentDashboards(Set<Exercise> exercises) {
        return exercises.stream()
                .filter(exercise -> exercise instanceof TextExercise || exercise instanceof ModelingExercise || exercise instanceof FileUploadExercise
                        || (exercise instanceof ProgrammingExercise && (exercise.getAssessmentType() != AUTOMATIC || exercise.getAllowComplaintsForAutomaticAssessments())))
                .collect(Collectors.toSet());
    }

    /**
     * Get a single course to enroll with eagerly loaded organizations and prerequisites.
     *
     * @param courseId the id of the course
     * @return the course entity
     */
    default Course findSingleWithOrganizationsAndPrerequisitesElseThrow(long courseId) {
        return getValueElseThrow(findSingleWithOrganizationsAndPrerequisites(courseId), courseId);
    }

    /**
     * Add organization to course, if not contained already
     *
     * @param courseId     the id of the course to add to the organization
     * @param organization the organization to add to the course
     */
    default void addOrganizationToCourse(long courseId, Organization organization) {
        Course course = findWithEagerOrganizationsElseThrow(courseId);
        if (!course.getOrganizations().contains(organization)) {
            course.getOrganizations().add(organization);
            save(course);
        }
    }

    /**
     * Remove organization from course, if currently contained
     *
     * @param courseId     the id of the course to remove from the organization
     * @param organization the organization to remove from the course
     */
    default void removeOrganizationFromCourse(long courseId, Organization organization) {
        Course course = findWithEagerOrganizationsElseThrow(courseId);
        if (course.getOrganizations().contains(organization)) {
            course.getOrganizations().remove(organization);
            save(course);
        }
    }

    /**
     * Returns a course by id with eagerly loaded exercises, plagiarism detection configuration, team assignment configuration, lectures and attachments.
     *
     * @param courseId The id of the course to find
     * @return the populated course
     * @throws EntityNotFoundException if no course was found
     */
    @NonNull
    default Course findByIdWithExercisesAndExerciseDetailsAndLecturesElseThrow(long courseId) {
        return getValueElseThrow(findWithEagerExercisesAndExerciseDetailsAndLecturesById(courseId), courseId);
    }

    @NonNull
    default Course findByIdWithLecturesElseThrow(long courseId) {
        return getValueElseThrow(findWithEagerLecturesById(courseId), courseId);
    }

    @NonNull
    default Course findByIdForUpdateElseThrow(long courseId) {
        return getValueElseThrow(findForUpdateById(courseId), courseId);
    }

    @NonNull
    default Course findWithEagerCompetenciesAndPrerequisitesByIdElseThrow(long courseId) {
        return getValueElseThrow(findWithEagerCompetenciesAndPrerequisitesById(courseId), courseId);
    }

    Page<Course> findByTitleIgnoreCaseContaining(String partialTitle, Pageable pageable);

    /**
     * Checks if the messaging feature is enabled for a course.
     *
     * @param courseId the id of the course
     * @return true if the messaging feature is enabled for the course, false otherwise
     */
    default boolean isMessagingEnabled(long courseId) {
        return informationSharingConfigurationIsOneOf(courseId, Set.of(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING));
    }

    /**
     * Checks if the communication feature is enabled for a course.
     *
     * @param courseId the id of the course
     * @return true if the communication feature is enabled for the course, false otherwise
     */
    default boolean isCommunicationEnabled(long courseId) {
        return informationSharingConfigurationIsOneOf(courseId,
                Set.of(CourseInformationSharingConfiguration.COMMUNICATION_ONLY, CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING));
    }

    /**
     * Utility method used to check whether a user is member of at least one organization of a given course
     *
     * @param user   the user to check, organizations must NOT be lazily loaded
     * @param course the course to check
     * @return true if the user is member of at least one organization of the course. false otherwise
     */
    default boolean checkIfUserIsMemberOfCourseOrganizations(User user, Course course) {
        boolean isMember = false;
        for (Organization organization : findWithEagerOrganizationsElseThrow(course.getId()).getOrganizations()) {
            if (user.getOrganizations().contains(organization)) {
                isMember = true;
                break;
            }
        }
        return isMember;
    }

    @Query("""
            SELECT COUNT(c) > 0
            FROM Course c
            WHERE c.id = :courseId
                AND c.learningPathsEnabled IS TRUE
            """)
    boolean hasLearningPathsEnabled(@Param("courseId") long courseId);

    /**
     * Retrieves all inactive courses that the user has access to.
     * Returns all such courses for admins, otherwise only courses where the user has any role.
     *
     * @param isAdmin whether the user is an admin
     * @param userId  the id of the user
     * @param now     the current time used to determine whether a course is inactive
     * @return a set of inactive courses that the user can access
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseForArchiveDTO(
                c.id, c.title, c.semester, c.color, c.courseIcon, c.testCourse,
                CASE WHEN :isAdmin = TRUE OR EXISTS (
                    SELECT managementRole FROM UserCourseRole managementRole
                    WHERE managementRole.course.id = c.id
                        AND managementRole.user.id = :userId
                        AND managementRole.role IN (
                            de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                            de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                            de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR
                        )
                ) THEN TRUE ELSE FALSE END
            )
            FROM Course c
            WHERE (:isAdmin = TRUE
                   OR EXISTS (
                       SELECT ucr FROM UserCourseRole ucr
                       WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                   ))
                AND c.endDate IS NOT NULL
                AND c.endDate < :now
            """)
    Set<CourseForArchiveDTO> findInactiveCoursesForUserRolesForArchive(@Param("isAdmin") boolean isAdmin, @Param("userId") Long userId, @Param("now") ZonedDateTime now);

    /**
     * Finds all courses where the user has at least a teaching assistant role (TA, editor, or instructor),
     * or all courses if the user is an admin.
     *
     * @param userId  the id of the user
     * @param isAdmin whether the user is an admin
     * @return a list of courses where the user has at least TA access
     */
    @Query("""
            SELECT c
            FROM Course c
            WHERE :isAdmin = TRUE
                OR EXISTS (
                    SELECT ucr FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                    AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                                    de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                    de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
               )
            """)
    List<Course> findCoursesForAtLeastTutor(@Param("userId") Long userId, @Param("isAdmin") boolean isAdmin);

    /**
     * Finds all courses where the user has any role (student, TA, editor, or instructor).
     *
     * @param userId  the id of the user
     * @param isAdmin whether the user is an admin
     * @return a list of courses accessible to the user
     */
    @Query("""
            SELECT c
            FROM Course c
            WHERE :isAdmin = TRUE
                OR EXISTS (
                    SELECT ucr FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id AND ucr.user.id = :userId
               )
            """)
    List<Course> findAllAccessibleCoursesForUser(@Param("userId") Long userId, @Param("isAdmin") boolean isAdmin);

    /**
     * Finds the same courses as {@link #findAllAccessibleCoursesForUser}, active and past alike, as the id, title and
     * active flag the global search course filter needs, without loading the course entities.
     *
     * @param userId  the id of the user
     * @param isAdmin whether the user is an admin
     * @param now     the current time, deciding which courses have ended
     * @return the courses accessible to the user
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseForSearchFilterDTO(
                c.id, c.title,
                CASE WHEN c.endDate IS NULL OR c.endDate >= :now THEN TRUE ELSE FALSE END
            )
            FROM Course c
            WHERE :isAdmin = TRUE
                OR EXISTS (
                    SELECT ucr FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id AND ucr.user.id = :userId
               )
            """)
    List<CourseForSearchFilterDTO> findAllAccessibleCoursesForSearchFilter(@Param("userId") long userId, @Param("isAdmin") boolean isAdmin, @Param("now") ZonedDateTime now);

    /**
     * Finds the courses among the requested ids where the user has any role (student, TA, editor, or instructor).
     * <p>
     * Same access rule as {@link #findAllAccessibleCoursesForUser}, narrowed in the query so a scoped request does not
     * load every accessible course only to drop most of them. Ids the user cannot access are simply not returned.
     *
     * @param userId    the id of the user
     * @param isAdmin   whether the user is an admin
     * @param courseIds the course ids the caller asked for
     * @return the requested courses the user can access
     */
    @Query("""
            SELECT c
            FROM Course c
            WHERE c.id IN :courseIds
                AND (:isAdmin = TRUE
                    OR EXISTS (
                        SELECT ucr FROM UserCourseRole ucr
                        WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                   ))
            """)
    List<Course> findAllAccessibleCoursesForUserAndIdIn(@Param("userId") Long userId, @Param("isAdmin") boolean isAdmin, @Param("courseIds") Collection<Long> courseIds);

    @Query("""
            SELECT course.timeZone
            FROM Course course
            WHERE course.id = :courseId
            """)
    Optional<String> getTimeZoneOfCourseById(@Param("courseId") long courseId);

    /**
     * Lists the courses where any of the users has the instructor role, newest course first.
     * <p>
     * One query for the whole batch instead of one per user. It selects only the scalars the course request overview
     * shows. The user, course and role form the key of {@code UserCourseRole}, so a course appears at most once per user.
     *
     * @param userIds the ids of the users
     * @return one row per user and course where the user is an instructor
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseRequestInstructorCourseRowDTO(ucr.user.id, c.id, c.title, c.shortName, c.semester, c.testCourse)
            FROM UserCourseRole ucr
                JOIN ucr.course c
            WHERE ucr.user.id IN :userIds
                AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR
            ORDER BY c.startDate DESC, c.title ASC, c.id ASC
            """)
    List<CourseRequestInstructorCourseRowDTO> findInstructorCoursesForUsers(@Param("userIds") Collection<Long> userIds);

    /**
     * Projects the fields the course overview container renders.
     * <p>
     * The endpoint used to load the whole {@code Course} to read a handful of scalars off it. Selecting them directly
     * means the successful path materialises no entity at all, so nothing can lazily initialise on the way out and the
     * response cannot drift as the entity gains fields.
     * <p>
     * The unread notification count lives outside this table, so the caller fills it in with
     * {@link CourseForOverviewDTO#withNotificationCount(long)}.
     *
     * @param courseId the course to project
     * @return the projected course, or empty when it does not exist
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseForOverviewDTO(
                course.id,
                course.title,
                course.startDate,
                course.endDate,
                course.color,
                course.courseIcon,
                course.testCourse,
                course.onlineCourse,
                course.enrollmentEnabled,
                course.enrollmentEndDate,
                course.unenrollmentEnabled,
                course.unenrollmentEndDate,
                course.courseInformationSharingConfiguration,
                course.courseInformationSharingMessagingCodeOfConduct,
                course.accuracyOfScores,
                course.presentationScore,
                course.maxComplaints,
                course.maxTeamComplaints,
                course.maxComplaintTimeDays,
                course.maxComplaintTextLimit,
                course.maxComplaintResponseTextLimit,
                course.maxRequestMoreFeedbackTimeDays,
                COALESCE(athenaConfig.gradingFeedbackEnabled, false),
                COALESCE(athenaConfig.formativeFeedbackEnabled, false))
            FROM Course course
                LEFT JOIN CourseAthenaConfig athenaConfig ON athenaConfig.course = course
            WHERE course.id = :courseId
            """)
    Optional<CourseForOverviewDTO> findForOverview(@Param("courseId") long courseId);
}
