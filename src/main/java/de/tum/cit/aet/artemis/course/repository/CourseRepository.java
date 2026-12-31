package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.domain.DomainObject_.ID;
import static de.tum.cit.aet.artemis.core.domain.UserCourseAssociation_.USER;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.account.domain.Organization;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.FaqState;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.core.util.StringUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseConfiguration;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.domain.Course_;
import de.tum.cit.aet.artemis.course.dto.ActiveCourseDTO;
import de.tum.cit.aet.artemis.course.dto.CourseContentAvailabilityDTO;
import de.tum.cit.aet.artemis.course.dto.CourseDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForArchiveDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForOverviewDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForRoleAssignmentDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForSearchFilterDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementOverviewDTO;
import de.tum.cit.aet.artemis.course.dto.CourseMemberDTO;
import de.tum.cit.aet.artemis.course.dto.CoursePrerequisiteRowDTO;
import de.tum.cit.aet.artemis.course.dto.CourseQuizRowDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRequestInstructorCourseRowDTO;
import de.tum.cit.aet.artemis.course.dto.CourseScoreColumnDTO;
import de.tum.cit.aet.artemis.course.dto.CoveredCourseDTO;
import de.tum.cit.aet.artemis.course.dto.EnrollableCourseDTO;
import de.tum.cit.aet.artemis.course.dto.ExerciseOverviewContextDTO;
import de.tum.cit.aet.artemis.course.dto.OnlineCourseDTO;
import de.tum.cit.aet.artemis.course.dto.SearchedCourseDTO;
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

    @Query("""
            SELECT u.id, u.login, COUNT(r.role) > 0, COUNT(r.role) FILTER (WHERE r.role IN :staffRoles) > 0,
                   c.onlineCourse, c.accuracyOfScores, c.presentationScore
            FROM Course c
                JOIN User u ON u.login = :login
                LEFT JOIN UserCourseRole r ON r.user = u AND r.course = c
            WHERE c.id = :courseId
            GROUP BY u.id, u.login, c.onlineCourse, c.accuracyOfScores, c.presentationScore
            """)
    Optional<ExerciseOverviewContextDTO> findExerciseOverviewContext(long courseId, String login, Collection<CourseRole> staffRoles);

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
        Course saved = save(course);
        ensureDefaultConfigurations(saved.getId());
        return saved;
    }

    /**
     * Stores a new course like {@link #saveWithDefaultConfigurations(Course)} and then writes the requested settings into its
     * new configuration row. Every other configuration starts with its defaults, for example with Athena switched off.
     *
     * @param course                 the new course to store
     * @param requestedConfiguration the requested settings; only its values are read
     * @return the stored course
     */
    default Course createWithConfiguration(Course course, CourseConfiguration requestedConfiguration) {
        Course saved = saveWithDefaultConfigurations(course);
        applyRequestedConfiguration(saved.getId(), requestedConfiguration);
        return saved;
    }

    /**
     * A course to create together with the settings that are stored in its configuration row.
     *
     * @param course                 the course, not stored yet
     * @param requestedConfiguration the requested settings; only its values are read
     */
    record NewCourse(Course course, CourseConfiguration requestedConfiguration) {
    }

    /**
     * Stores new courses that belong together, so that either all of them exist afterwards or none of them. This is the one
     * exception to the rule of {@link #createWithConfiguration(Course, CourseConfiguration)} that each statement commits on its own: when the
     * insert of a later course fails, for example because its short name was taken in the meantime, the earlier courses must
     * not stay behind, as the next attempt would then be refused because of their short names. The transaction covers only the
     * storing of the courses; what the caller does afterwards, such as creating the default channels, is not part of it.
     *
     * @param newCourses the new courses to store, each with its requested settings
     * @return the stored courses in the order of the given courses
     */
    @Transactional // ok because the courses must be stored together
    default List<Course> createAllWithConfigurations(List<NewCourse> newCourses) {
        return newCourses.stream().map(newCourse -> createWithConfiguration(newCourse.course(), newCourse.requestedConfiguration())).toList();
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
     * available for practice, an exam already visible to the user, student Smart Quizzes enabled and presentation
     * assessments enabled.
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
     * @param login         the user asking, for the user-scoped exam visibility check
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
                            OR EXISTS (SELECT 1 FROM ExamUser eu WHERE eu.exam = e AND eu.user.id = viewer.id)
                            OR EXISTS (SELECT 1 FROM UserCourseRole ucr WHERE ucr.user.id = viewer.id AND ucr.course.id = :courseId AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT, de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR, de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR))
                        )
                ) THEN TRUE ELSE FALSE END,
                CASE WHEN EXISTS (SELECT 1 FROM HyperionCourseSettingsEntity h WHERE h.courseId = :courseId AND h.studentPracticeEnabled = TRUE) THEN TRUE ELSE FALSE END,
                c.courseInformationSharingConfiguration, c.learningPathsEnabled,
                CASE WHEN EXISTS (SELECT 1 FROM CourseConfiguration cfg WHERE cfg.courseId = :courseId AND cfg.presentationAssessmentsEnabled = TRUE) THEN TRUE ELSE FALSE END
            )
            FROM Course c
                JOIN User viewer ON viewer.login = :login
            WHERE c.id = :courseId
            """)
    Optional<CourseContentAvailabilityDTO> findContentAvailability(@Param("courseId") long courseId, @Param("login") String login, @Param("acceptedState") FaqState acceptedState,
            @Param("now") ZonedDateTime now);

    @Query("""
            SELECT c.courseInformationSharingConfiguration
            FROM Course c
            WHERE c.id = :courseId
            """)
    Optional<CourseInformationSharingConfiguration> findInformationSharingConfiguration(long courseId);

    /** The team limit can be missing in the database. */
    record ComplaintLimits(long userId, boolean enabled, int individualLimit, @Nullable Integer teamLimit) {
    }

    @Query("""
            SELECT u.id, c.maxComplaintTimeDays > 0, c.maxComplaints, c.maxTeamComplaints
            FROM Course c, User u
            WHERE c.id = :courseId AND u.login = :login
            """)
    Optional<ComplaintLimits> findComplaintLimits(long courseId, String login);

    /**
     * Finds all courses that ended before the given date. Used by the data-privacy retention cleanup to determine which
     * old courses are due for a student-data reset. The course configuration is not part of the result: the cleanup
     * reads it with {@code CourseConfigurationRepository.findConfigurationsByCourseIds}, in one query for all of them.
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
     * the cleanup reads it with {@code CourseConfigurationRepository.findConfigurationsByCourseIds}.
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
     * The dropdown and notification subscriptions share the same active window and membership rules.
     * A user can have multiple roles in a course.
     *
     * @param userId     the requesting user
     * @param admin      whether administrator access is active
     * @param now        the instant at which the course must be active
     * @param projection the fields needed by the caller
     * @param <T>        the result record type
     * @return the visible active courses
     */
    default <T> Set<T> findActiveForUser(long userId, boolean admin, ZonedDateTime now, Class<T> projection) {
        Specification<Course> visible = (course, query, builder) -> {
            var active = builder.and(builder.lessThanOrEqualTo(course.get(Course_.START_DATE), now), builder.greaterThanOrEqualTo(course.get(Course_.END_DATE), now));
            if (admin) {
                return active;
            }
            query.distinct(true);
            var role = course.join(Course_.COURSE_ROLES);
            return builder.and(active, builder.equal(role.get(USER).get(ID), userId));
        };
        List<T> courses = findBy(visible, query -> query.as(projection).all());
        return new HashSet<>(courses);
    }

    /**
     * Returns all courses for the consolidated course dashboard, without their exercises. Active courses are included for every enrolled role;
     * courses that have not started yet are included only when the user has a management role. An administrator sees every course that has not ended.
     *
     * @param userId  the id of the user
     * @param isAdmin whether administrator access is active
     * @param now     the current time used to determine whether a course is active or has ended
     * @return the courses visible to the user on the consolidated dashboard
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.course.dto.CourseDashboardDTO(
                c.id, c.title, c.shortName, c.description, c.semester, c.startDate, c.endDate, c.testCourse, c.language, c.defaultProgrammingLanguage, c.timeZone,
                c.color, c.courseIcon, c.enrollmentEnabled, c.unenrollmentEnabled, c.enrollmentStartDate, c.enrollmentEndDate, c.unenrollmentEndDate,
                c.enrollmentConfirmationMessage, c.onlineCourse, c.courseInformationSharingConfiguration, c.courseInformationSharingMessagingCodeOfConduct,
                c.maxComplaints, c.maxTeamComplaints, c.maxComplaintTimeDays, c.maxRequestMoreFeedbackTimeDays, c.maxComplaintTextLimit,
                c.maxComplaintResponseTextLimit, c.presentationScore, c.maxPoints, c.accuracyOfScores, c.learningPathsEnabled)
            FROM Course c
            WHERE c.endDate >= :now
                AND (
                    :isAdmin = TRUE
                    OR EXISTS (
                        SELECT ucr FROM UserCourseRole ucr
                        WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                            AND (
                                c.startDate <= :now
                                OR ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                                                de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                                de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                            )
                    )
                )
            """)
    List<CourseDashboardDTO> findDashboardCourses(@Param("userId") long userId, @Param("isAdmin") boolean isAdmin, @Param("now") ZonedDateTime now);

    /**
     * Returns the active courses with learning paths enabled in which the given user holds any role. Equivalent to
     * {@link #findActiveForUser} with the additional {@code learningPathsEnabled} filter, so callers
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

    /** Selects the enrollment settings of the courses {@code c} for the user with the login {@code :login}. */
    String SELECT_ENROLLABLE_COURSE = """
            SELECT new de.tum.cit.aet.artemis.course.dto.EnrollableCourseDTO(
                c.id, c.title, c.description, c.semester, c.enrollmentConfirmationMessage, c.enrollmentEnabled, c.enrollmentStartDate, c.enrollmentEndDate, c.onlineCourse,
                CASE WHEN EXISTS (
                        SELECT organization.id
                        FROM Course limitedCourse
                            JOIN limitedCourse.organizations organization
                        WHERE limitedCourse.id = c.id
                    )
                    AND NOT EXISTS (
                        SELECT ownOrganization.id
                        FROM User viewer
                            JOIN viewer.organizations ownOrganization
                        WHERE viewer.login = :login
                            AND ownOrganization.id IN (
                                SELECT courseOrganization.id
                                FROM Course organizationCourse
                                    JOIN organizationCourse.organizations courseOrganization
                                WHERE organizationCourse.id = c.id
                            )
                    )
                    THEN TRUE ELSE FALSE END
            )
            FROM Course c
            """;

    /**
     * Finds the courses that are open for enrollment and in which the user is not a student yet.
     *
     * @param login the login of the user
     * @param now   the time at which the enrollment has to be open
     * @return the enrollment settings of the courses
     */
    @Query(SELECT_ENROLLABLE_COURSE + """
            WHERE c.enrollmentEnabled = TRUE
                AND c.enrollmentStartDate <= :now
                AND c.enrollmentEndDate >= :now
                AND NOT EXISTS (
                    SELECT ucr.id
                    FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id
                        AND ucr.user.login = :login
                        AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                )
            """)
    List<EnrollableCourseDTO> findAllEnrollmentActiveForUser(@Param("login") String login, @Param("now") ZonedDateTime now);

    @Query(SELECT_ENROLLABLE_COURSE + """
            WHERE c.id = :courseId
            """)
    Optional<EnrollableCourseDTO> findEnrollableCourse(@Param("courseId") long courseId, @Param("login") String login);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CoursePrerequisiteRowDTO(
                c.id, prerequisite.id, prerequisite.title, prerequisite.description, prerequisite.taxonomy, prerequisite.softDueDate, prerequisite.masteryThreshold,
                prerequisite.optional
            )
            FROM Course c
                JOIN c.prerequisites prerequisite
            WHERE c.id IN :courseIds
            """)
    List<CoursePrerequisiteRowDTO> findPrerequisitesByCourseIds(@Param("courseIds") Collection<Long> courseIds);

    /**
     * @param courseId course being archived
     * @return all score columns, including unreleased and bonus exercises
     */
    @Query("""
            SELECT e.id, e.title, e.maxPoints, TYPE(e)
            FROM Exercise e
            WHERE e.course.id = :courseId
                AND e.includedInOverallScore <> de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore.NOT_INCLUDED
            """)
    List<CourseScoreColumnDTO> findScoreColumnsForExport(@Param("courseId") long courseId);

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
     * Fetches the online courses of an LTI platform in which the user is an instructor. The configuration holds the key to its course, so the query starts
     * from it; every course returned belongs to the platform with the given registration id.
     *
     * @param registrationId The LTI platform's registration ID.
     * @param userId         the id of the user who has to be an instructor of the courses
     * @return the courses
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.OnlineCourseDTO(
                course.id, course.title, course.shortName, onlineCourseConfiguration.ltiPlatformConfiguration.registrationId, course.startDate, course.endDate, course.description
            )
            FROM OnlineCourseConfiguration onlineCourseConfiguration
                JOIN onlineCourseConfiguration.course course
            WHERE course.onlineCourse = TRUE
                AND onlineCourseConfiguration.ltiPlatformConfiguration.registrationId = :registrationId
                AND EXISTS (
                    SELECT ucr.id
                    FROM UserCourseRole ucr
                    WHERE ucr.course.id = course.id
                        AND ucr.user.id = :userId
                        AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR
                )
            """)
    List<OnlineCourseDTO> findOnlineCoursesOfInstructor(@Param("registrationId") String registrationId, @Param("userId") long userId);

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

    @Query("""
            SELECT c.id, c.title, q.id, q.title, q.shortName
            FROM QuizExercise q
                JOIN q.course c
            WHERE EXISTS (
                SELECT 1
                FROM UserCourseRole ucr
                WHERE ucr.course.id = c.id
                    AND ucr.user.id = :userId
                    AND ucr.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR,
                                     de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
            )
            """)
    List<CourseQuizRowDTO> findQuizSelectionRowsForEditorOrInstructor(@Param("userId") long userId);

    @Query("""
            SELECT c.id, c.title, q.id, q.title, q.shortName
            FROM QuizExercise q
                JOIN q.course c
            """)
    List<CourseQuizRowDTO> findAllQuizSelectionRows();

    /**
     * Includes contact and registration data for the authorized course member lists.
     *
     * @param courseId the ID of the course
     * @param role     the requested course role
     * @return the non-deleted members with this role
     */
    @Query("""
            SELECT u.id, u.login, u.firstName, u.lastName, u.email, u.registrationNumber, u.imageUrl, u.activated, u.internal
            FROM UserCourseRole r
                JOIN r.user u
            WHERE r.course.id = :courseId
                AND r.role = :role
                AND u.deleted = FALSE
            """)
    Set<CourseMemberDTO> findMembersByCourseIdAndRole(@Param("courseId") long courseId, @Param("role") CourseRole role);

    interface WeeklyActivity {

        int getWeekIndex();

        long getStudents();
    }

    // Only the first bucket can start on the preceding UTC Sunday. Clamp before counting distinct
    // students so a student active on both sides of that boundary is still counted just once.
    @Query("""
            SELECT GREATEST(0, CAST(FLOOR(TIMESTAMPDIFF(DAY, :firstMonday, CAST(s.submissionDate AS LocalDate)) / 7.0) AS Integer)) AS weekIndex,
                   COUNT(DISTINCT p.student.id) AS students
            FROM StudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.id IN :exerciseIds
                AND s.submissionDate BETWEEN :startDate AND :endDate
                AND p.student.id IS NOT NULL
            GROUP BY weekIndex
            """)
    List<WeeklyActivity> getActiveStudents(Set<Long> exerciseIds, ZonedDateTime startDate, ZonedDateTime endDate, LocalDate firstMonday);

    /**
     * Management also includes upcoming courses. Only the end date matters for the active filter.
     *
     * @param userId     the requesting user
     * @param admin      whether administrator access is active
     * @param onlyActive whether to exclude courses whose end date has passed
     * @param now        the instant used to check the end date
     * @return one overview row per visible course
     */
    @Query("""
            SELECT c.id, c.title, c.shortName, c.description, c.startDate, c.endDate, c.semester,
                c.testCourse, c.color, c.courseIcon, c.timeZone, c.courseInformationSharingConfiguration
            FROM Course c
            WHERE (:onlyActive = FALSE OR c.endDate >= :now)
                AND (:admin = TRUE OR EXISTS (
                    SELECT 1
                    FROM UserCourseRole r
                    WHERE r.course = c AND r.user.id = :userId
                        AND r.role IN (de.tum.cit.aet.artemis.core.domain.CourseRole.TEACHING_ASSISTANT,
                            de.tum.cit.aet.artemis.core.domain.CourseRole.EDITOR, de.tum.cit.aet.artemis.core.domain.CourseRole.INSTRUCTOR)
                ))
            """)
    List<CourseManagementOverviewDTO> findForManagementOverview(@Param("userId") long userId, @Param("admin") boolean admin, @Param("onlyActive") boolean onlyActive,
            @Param("now") ZonedDateTime now);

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
     * Get the enrollment settings of a single course for a user.
     *
     * @param courseId the id of the course
     * @param login    the login of the user who wants to enroll
     * @return the enrollment settings of the course
     */
    default EnrollableCourseDTO findEnrollableCourseElseThrow(long courseId, String login) {
        return getArbitraryValueElseThrow(findEnrollableCourse(courseId, login), String.valueOf(courseId));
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

    Page<CoveredCourseDTO> findByTitleIgnoreCaseContaining(String partialTitle, Pageable pageable);

    Page<CoveredCourseDTO> findAllBy(Pageable pageable);

    /**
     * Checks if the messaging feature is enabled for a course.
     *
     * @param courseId the id of the course
     * @return true if the messaging feature is enabled for the course, false otherwise
     */
    default boolean isMessagingEnabled(long courseId) {
        return findInformationSharingConfiguration(courseId).map(CourseInformationSharingConfiguration::isMessagingEnabled).orElse(false);
    }

    /**
     * Checks if the communication feature is enabled for a course.
     *
     * @param courseId the id of the course
     * @return true if the communication feature is enabled for the course, false otherwise
     */
    default boolean isCommunicationEnabled(long courseId) {
        return findInformationSharingConfiguration(courseId).map(CourseInformationSharingConfiguration::isAnyCommunicationEnabled).orElse(false);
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
            SELECT c.id, c.title, c.shortName, c.description, c.semester, c.startDate, c.endDate, c.enrollmentStartDate, c.enrollmentEndDate, c.unenrollmentEndDate, c.testCourse,
                c.language, c.defaultProgrammingLanguage, c.timeZone, c.color, c.courseIcon, c.courseArchivePath, c.enrollmentEnabled, c.unenrollmentEnabled,
                c.enrollmentConfirmationMessage, c.onboardingDone, c.onlineCourse, c.courseInformationSharingConfiguration, c.courseInformationSharingMessagingCodeOfConduct,
                c.maxComplaints, c.maxTeamComplaints, c.maxComplaintTimeDays, c.maxRequestMoreFeedbackTimeDays, c.maxComplaintTextLimit, c.maxComplaintResponseTextLimit,
                c.presentationScore, c.maxPoints, c.accuracyOfScores, c.learningPathsEnabled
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
    List<CourseManagementDTO> findCoursesForAtLeastTutor(@Param("userId") Long userId, @Param("isAdmin") boolean isAdmin);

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
     * Finds the same courses as {@link #findAllAccessibleCoursesForUser}, as the fields the global search needs to build its access filter and to rank and label its results.
     *
     * @param userId  the id of the user
     * @param isAdmin whether the user is an admin
     * @return the courses accessible to the user
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.SearchedCourseDTO(c.id, c.title, c.endDate, c.courseInformationSharingConfiguration)
            FROM Course c
            WHERE :isAdmin = TRUE
                OR EXISTS (
                    SELECT ucr FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id AND ucr.user.id = :userId
               )
            """)
    List<SearchedCourseDTO> findAllAccessibleCoursesForSearch(@Param("userId") long userId, @Param("isAdmin") boolean isAdmin);

    /**
     * Finds the courses among the requested ids where the user has any role (student, TA, editor, or instructor).
     * <p>
     * Same access rule as {@link #findAllAccessibleCoursesForSearch}, narrowed in the query so a scoped request does not
     * load every accessible course only to drop most of them. Ids the user cannot access are simply not returned.
     *
     * @param userId    the id of the user
     * @param isAdmin   whether the user is an admin
     * @param courseIds the course ids the caller asked for
     * @return the requested courses the user can access
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.SearchedCourseDTO(c.id, c.title, c.endDate, c.courseInformationSharingConfiguration)
            FROM Course c
            WHERE c.id IN :courseIds
                AND (:isAdmin = TRUE
                    OR EXISTS (
                        SELECT ucr FROM UserCourseRole ucr
                        WHERE ucr.course.id = c.id AND ucr.user.id = :userId
                   ))
            """)
    List<SearchedCourseDTO> findAccessibleCoursesForSearchByIds(@Param("userId") long userId, @Param("isAdmin") boolean isAdmin, @Param("courseIds") Collection<Long> courseIds);

    List<SearchedCourseDTO> findSearchedCoursesByIdIn(Collection<Long> courseIds);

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
     * Count only this viewer's unseen notifications in the same statement.
     *
     * @param login    the authenticated viewer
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
                COALESCE(athenaConfig.formativeFeedbackEnabled, false),
                (SELECT COUNT(status) FROM UserCourseNotificationStatus status
                    WHERE status.user.login = :login AND status.courseNotification.course.id = :courseId AND status.status = 0))
            FROM Course course
                LEFT JOIN CourseAthenaConfig athenaConfig ON athenaConfig.course = course
            WHERE course.id = :courseId
            """)
    Optional<CourseForOverviewDTO> findForOverview(long courseId, String login);
}
