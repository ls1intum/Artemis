package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseLinksDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.course.repository.CourseSeriesRepository;

/**
 * Links the instances of a recurring course into a series and links a test course to the course it exists for.
 * <p>
 * A series only groups courses. The previous instance of a course is the course of the same series with the latest earlier
 * start date, so nothing has to be repaired when a course in the middle is deleted. A test course is never a member of a
 * series: it points at its main course, which can be in one.
 */
@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseLinkService {

    private static final String ENTITY_NAME = "course";

    private final CourseRepository courseRepository;

    private final CourseSeriesRepository courseSeriesRepository;

    private final AuthorizationCheckService authCheckService;

    public CourseLinkService(CourseRepository courseRepository, CourseSeriesRepository courseSeriesRepository, AuthorizationCheckService authCheckService) {
        this.courseRepository = courseRepository;
        this.courseSeriesRepository = courseSeriesRepository;
        this.authCheckService = authCheckService;
    }

    /**
     * Reads the links of a course.
     *
     * @param course the course
     * @return its series, its main course and its derived previous instance
     */
    public CourseLinksDTO getLinks(Course course) {
        Long previousCourseId = null;
        if (course.getSeriesId() != null && !course.isTestCourse()) {
            previousCourseId = courseRepository.findPreviousInstance(course.getSeriesId(), course.getStartDate(), course.getId()).map(Course::getId).orElse(null);
        }
        return new CourseLinksDTO(course.getSeriesId(), course.getMainCourseId(), previousCourseId);
    }

    /**
     * Makes a course an instance of the same recurring course as another one, on behalf of a user.
     *
     * @param course   the course that continues the previous one
     * @param previous the earlier instance
     * @param user     the user who asks; must be at least an instructor in both courses
     * @throws AccessForbiddenException if the user is no instructor in one of the courses
     * @throws BadRequestAlertException if the link is not valid, see {@link #joinSeriesOf(Course, Course)}
     */
    public void setPreviousCourse(Course course, Course previous, User user) {
        if (!authCheckService.isAtLeastInstructorInCourse(course, user)) {
            throw new AccessForbiddenException(ENTITY_NAME, course.getId());
        }
        if (!authCheckService.isAtLeastInstructorInCourse(previous, user)) {
            throw new AccessForbiddenException(ENTITY_NAME, previous.getId());
        }
        joinSeriesOf(course, previous);
    }

    /**
     * Makes a course an instance of the same recurring course as another one, without checking who asks. Callers check the
     * permissions themselves. A series is created when neither course has one.
     *
     * @param course   the course that continues the previous one
     * @param previous the earlier instance
     * @throws BadRequestAlertException with the key {@code courseLinkSelf} for the same course, {@code courseLinkTestCourse} if
     *                                      one of them is a test course, {@code courseLinkPreviousNotEarlier} if the previous course does
     *                                      not start before the course, and {@code courseLinkDifferentSeries} if both are in different
     *                                      series already
     */
    public void joinSeriesOf(Course course, Course previous) {
        if (course.getId().equals(previous.getId())) {
            throw new BadRequestAlertException("A course cannot be its own previous course", ENTITY_NAME, "courseLinkSelf");
        }
        if (course.isTestCourse() || previous.isTestCourse()) {
            throw new BadRequestAlertException("A test course is not an instance of a recurring course", ENTITY_NAME, "courseLinkTestCourse");
        }
        if (!previous.getStartDate().isBefore(course.getStartDate())) {
            // The previous instance is derived from the start dates, so a course that does not start earlier would never be the previous one
            throw new BadRequestAlertException("The previous course must start before the course", ENTITY_NAME, "courseLinkPreviousNotEarlier");
        }
        Long courseSeriesId = course.getSeriesId();
        Long previousSeriesId = previous.getSeriesId();
        if (courseSeriesId != null && previousSeriesId != null) {
            if (!courseSeriesId.equals(previousSeriesId)) {
                throw new BadRequestAlertException("The courses belong to different series. Remove one of them from its series first.", ENTITY_NAME, "courseLinkDifferentSeries");
            }
        }
        else if (previousSeriesId != null) {
            courseRepository.updateSeriesId(course.getId(), previousSeriesId);
        }
        else if (courseSeriesId != null) {
            courseRepository.updateSeriesId(previous.getId(), courseSeriesId);
        }
        else {
            courseSeriesRepository.createSeriesFor(previous.getTitle(), List.of(course.getId(), previous.getId()));
        }
    }

    /**
     * Takes a course out of its series. A series that has no course left is deleted.
     *
     * @param course the course to remove, nothing happens if it is in no series
     */
    public void removeFromSeries(Course course) {
        Long seriesId = course.getSeriesId();
        if (seriesId == null) {
            return;
        }
        courseRepository.updateSeriesId(course.getId(), null);
        deleteSeriesIfWithoutCourses(seriesId);
    }

    /**
     * Deletes a series that has no course left, for example after its last course was deleted.
     *
     * @param seriesId the series, nothing happens for null or for a series that still has courses
     */
    public void deleteSeriesIfWithoutCourses(Long seriesId) {
        if (seriesId != null) {
            courseSeriesRepository.deleteIfWithoutCourses(seriesId);
        }
    }

    /**
     * Keeps the links consistent when a course update turns the test course flag on or off. Call it after the update was
     * applied to the entity and before it is saved.
     * <ul>
     * <li>A course that has test courses cannot become a test course, because a test course is never the main course of another one.</li>
     * <li>A course in a series cannot become a test course, because test courses are in no series.</li>
     * <li>A test course that stops being one no longer has a main course.</li>
     * </ul>
     *
     * @param course        the updated course
     * @param wasTestCourse whether the course was a test course before the update
     * @throws BadRequestAlertException with the key {@code courseLinkHasTestCourses} or {@code courseLinkInSeries}
     */
    public void applyTestCourseChange(Course course, boolean wasTestCourse) {
        if (!wasTestCourse && course.isTestCourse()) {
            if (courseRepository.existsByMainCourseId(course.getId())) {
                throw new BadRequestAlertException("A course that has test courses cannot become a test course itself", ENTITY_NAME, "courseLinkHasTestCourses");
            }
            if (course.getSeriesId() != null) {
                throw new BadRequestAlertException("A course in a series cannot become a test course. Remove it from the series first.", ENTITY_NAME, "courseLinkInSeries");
            }
        }
        else if (wasTestCourse && !course.isTestCourse()) {
            course.setMainCourseId(null);
        }
    }

    /**
     * Links a test course to the course it exists for.
     *
     * @param testCourse the test course
     * @param mainCourse the course the test course exists for
     * @throws BadRequestAlertException with the key {@code courseLinkSelf}, {@code courseLinkNotATestCourse} if the first course
     *                                      is no test course, or {@code courseLinkMainCourseIsTestCourse} if the second one is
     */
    public void setMainCourse(Course testCourse, Course mainCourse) {
        if (testCourse.getId().equals(mainCourse.getId())) {
            throw new BadRequestAlertException("A course cannot be its own main course", ENTITY_NAME, "courseLinkSelf");
        }
        if (!testCourse.isTestCourse()) {
            throw new BadRequestAlertException("Only a test course can have a main course", ENTITY_NAME, "courseLinkNotATestCourse");
        }
        if (mainCourse.isTestCourse()) {
            throw new BadRequestAlertException("A test course cannot be the main course of another test course", ENTITY_NAME, "courseLinkMainCourseIsTestCourse");
        }
        courseRepository.updateMainCourseId(testCourse.getId(), mainCourse.getId());
    }
}
