package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * The links of a course to other courses: the series of a recurring course and, for a test course, the course it exists for, and the search of the courses to
 * import from, which ranks them by these links.
 * <p>
 * Kept separate from {@link CourseRepository} because the links are written only by these statements, under the row lock that
 * {@link CourseSeriesRepository} also takes when a course joins a series, so that a settings save and a link never both act on stale state.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseLinkRepository extends ArtemisJpaRepository<Course, Long> {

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
     * Locks the row of a course until the end of the transaction, the same lock {@link CourseSeriesRepository#lockCoursesInOrder} takes before a course joins a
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
     * Links a test course to the course it exists for. Both courses are locked, in the order of their ids so that two links cannot wait for each other, and their test
     * course flags are read under these locks: the link is neither made to a main course that a settings save turned into a test course meanwhile, nor stored on a test
     * course that a settings save turned into a regular course. Later saves of that kind see the link.
     *
     * @param testCourseId the test course
     * @param mainCourseId the course the test course exists for
     * @throws BadRequestAlertException with the key {@code courseLinkMainCourseIsTestCourse} if the main course is a test course by now, or {@code courseLinkNotATestCourse}
     *                                      if the test course is none anymore
     * @throws EntityNotFoundException  if one of the courses no longer exists
     */
    @Transactional // ok because both courses are locked, their test course flags read and the link stored together
    default void linkToMainCourse(long testCourseId, long mainCourseId) {
        boolean testCourseFirst = testCourseId < mainCourseId;
        Boolean firstIsTestCourse = lockCourseAndFindTestCourseById(testCourseFirst ? testCourseId : mainCourseId).orElse(null);
        Boolean secondIsTestCourse = lockCourseAndFindTestCourseById(testCourseFirst ? mainCourseId : testCourseId).orElse(null);
        Boolean testCourseIsTestCourse = testCourseFirst ? firstIsTestCourse : secondIsTestCourse;
        Boolean mainCourseIsTestCourse = testCourseFirst ? secondIsTestCourse : firstIsTestCourse;
        if (mainCourseIsTestCourse == null) {
            throw new EntityNotFoundException("Course", mainCourseId);
        }
        if (testCourseIsTestCourse == null) {
            throw new EntityNotFoundException("Course", testCourseId);
        }
        if (mainCourseIsTestCourse) {
            throw new BadRequestAlertException("A test course cannot be the main course of another test course", Course.ENTITY_NAME, "courseLinkMainCourseIsTestCourse");
        }
        if (!testCourseIsTestCourse) {
            throw new BadRequestAlertException("Only a test course can have a main course", Course.ENTITY_NAME, "courseLinkNotATestCourse");
        }
        updateMainCourseId(testCourseId, mainCourseId);
    }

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
}
