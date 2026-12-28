package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseRequestUtilService;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseSeries;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.repository.CourseLinkRepository;
import de.tum.cit.aet.artemis.course.repository.CourseSeriesRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/**
 * What happens to the links of a course when the course is deleted and when it becomes or stops being a test course.
 */
class CourseLinkDeletionIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courselinkdeletion";

    @Autowired
    private RequestUtilService request;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private CourseLinkRepository courseLinkRepository;

    @Autowired
    private CourseSeriesRepository courseSeriesRepository;

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void deleteCourse_withTestCourses_keepsThemWithoutMainCourse() throws Exception {
        Course mainCourse = createCourse(false);
        Course testCourse = createCourse(true);
        courseLinkRepository.updateMainCourseId(testCourse.getId(), mainCourse.getId());

        request.delete("/api/admin/courses/" + mainCourse.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitCourseDeletion(mainCourse.getId());

        Course reloadedTestCourse = courseRepository.findByIdElseThrow(testCourse.getId());
        assertThat(reloadedTestCourse.getMainCourseId()).isNull();
        assertThat(reloadedTestCourse.isTestCourse()).isTrue();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void deleteCourse_lastMemberOfSeries_deletesTheSeries() throws Exception {
        CourseSeries series = courseSeriesRepository.save(new CourseSeries("Series"));
        Course first = createCourse(false);
        Course second = createCourse(false);
        courseSeriesRepository.assignCourses(series.getId(), List.of(first.getId(), second.getId()));

        request.delete("/api/admin/courses/" + first.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitCourseDeletion(first.getId());
        assertThat(courseSeriesRepository.existsById(series.getId())).isTrue();

        request.delete("/api/admin/courses/" + second.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitCourseDeletion(second.getId());
        assertThat(courseSeriesRepository.existsById(series.getId())).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCourse_turningTestCourseOnWhileItHasTestCourses_isRejected() throws Exception {
        Course mainCourse = createCourse(false);
        Course testCourse = createCourse(true);
        courseLinkRepository.updateMainCourseId(testCourse.getId(), mainCourse.getId());

        mainCourse.setTestCourse(true);
        request.putWithMultipartFile("/api/course/courses/" + mainCourse.getId(), CourseRequestUtilService.toCourseUpdateDTO(mainCourse), "course", null, CourseManagementDTO.class,
                HttpStatus.BAD_REQUEST, null);

        assertThat(courseRepository.findByIdElseThrow(mainCourse.getId()).isTestCourse()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCourse_turningTestCourseOnWhileInSeries_isRejected() throws Exception {
        CourseSeries series = courseSeriesRepository.save(new CourseSeries("Series"));
        Course course = createCourse(false);
        courseSeriesRepository.assignCourses(series.getId(), List.of(course.getId()));

        course.setTestCourse(true);
        request.putWithMultipartFile("/api/course/courses/" + course.getId(), CourseRequestUtilService.toCourseUpdateDTO(course), "course", null, CourseManagementDTO.class,
                HttpStatus.BAD_REQUEST, null);

        assertThat(courseRepository.findByIdElseThrow(course.getId()).isTestCourse()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCourse_turningTestCourseOffClearsTheMainCourse() throws Exception {
        Course mainCourse = createCourse(false);
        Course testCourse = createCourse(true);
        courseLinkRepository.updateMainCourseId(testCourse.getId(), mainCourse.getId());

        testCourse.setTestCourse(false);
        request.putWithMultipartFile("/api/course/courses/" + testCourse.getId(), CourseRequestUtilService.toCourseUpdateDTO(testCourse), "course", null, CourseManagementDTO.class,
                HttpStatus.OK, null);

        Course reloaded = courseRepository.findByIdElseThrow(testCourse.getId());
        assertThat(reloaded.isTestCourse()).isFalse();
        assertThat(reloaded.getMainCourseId()).isNull();
    }

    private Course createCourse(boolean testCourse) {
        Course course = courseUtilService.createCourse();
        course.setTestCourse(testCourse);
        course.setStartDate(ZonedDateTime.parse("2026-01-01T00:00:00Z"));
        course = courseRepository.save(course);
        // The roles are written last: saving a course that was read before would remove them again.
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        return course;
    }
}
