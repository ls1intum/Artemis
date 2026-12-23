package de.tum.cit.aet.artemis.core.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.dto.CourseManagementOverviewDTO;
import de.tum.cit.aet.artemis.course.service.CourseOverviewService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class CourseOverviewServiceTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courseoverviewservice";

    @Autowired
    private CourseOverviewService courseOverviewService;

    @Autowired
    private UserTestRepository userRepository;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 1);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testGetOverviewAsAdmin() {
        // Minimal testcase: Admins always see all courses
        // Add two courses, one not active
        var course = courseUtilService.addEmptyCourse();
        var inactiveCourse = courseUtilService.createCourse();
        inactiveCourse.setEndDate(ZonedDateTime.now().minusDays(7));
        courseRepository.save(inactiveCourse);

        var courses = courseOverviewService.getAllCoursesForManagementOverview(false);
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).contains(inactiveCourse.getId(), course.getId());

        courses = courseOverviewService.getAllCoursesForManagementOverview(true);
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).contains(course.getId());
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).doesNotContain(inactiveCourse.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetOverviewAsInstructor() {
        // Testcase: Instructors see their courses
        // Add three courses, containing one not active and one not belonging to the instructor
        var course = courseUtilService.addEmptyCourse();
        var inactiveCourse = courseUtilService.createCourse();
        inactiveCourse.setEndDate(ZonedDateTime.now().minusDays(7));
        courseRepository.save(inactiveCourse);
        var instructorsCourse = courseUtilService.createCourse();
        instructorsCourse.setStartDate(ZonedDateTime.now().plusDays(2));
        instructorsCourse.setEndDate(ZonedDateTime.now().plusDays(3));
        instructorsCourse.setCourseIcon("test-icon.png");
        courseRepository.save(instructorsCourse);

        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        userUtilService.enrollUserInCourse(instructor, inactiveCourse, CourseRole.INSTRUCTOR);
        userUtilService.enrollUserInCourse(instructor, instructorsCourse, CourseRole.INSTRUCTOR);

        userUtilService.enrollUserInCourse(instructor, instructorsCourse, CourseRole.EDITOR);
        var courses = courseOverviewService.getAllCoursesForManagementOverview(false);
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).containsOnlyOnce(instructorsCourse.getId());
        var upcoming = courses.stream().filter(row -> row.id() == instructorsCourse.getId()).findFirst().orElseThrow();
        assertThat(upcoming.courseIcon()).isEqualTo(instructorsCourse.getCourseIcon()).endsWith("/icons/test-icon.png");
        assertThat(upcoming.title()).isEqualTo(instructorsCourse.getTitle());
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).contains(inactiveCourse.getId());
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).doesNotContain(course.getId());

        courses = courseOverviewService.getAllCoursesForManagementOverview(true);
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).contains(instructorsCourse.getId());
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).doesNotContain(inactiveCourse.getId());
        assertThat(courses).extracting(CourseManagementOverviewDTO::id).doesNotContain(course.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOverviewAsStudent() {
        // Testcase: Students should not see courses
        // Add three courses, containing one not active and one not belonging to the student
        courseUtilService.addEmptyCourse();
        var inactiveCourse = courseUtilService.createCourse();
        inactiveCourse.setEndDate(ZonedDateTime.now().minusDays(7));
        courseRepository.save(inactiveCourse);
        var instructorsCourse = courseUtilService.createCourse();
        courseRepository.save(instructorsCourse);

        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.enrollUserInCourse(student, inactiveCourse, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(student, instructorsCourse, CourseRole.STUDENT);

        var courses = courseOverviewService.getAllCoursesForManagementOverview(false);
        assertThat(courses).isEmpty();

        courses = courseOverviewService.getAllCoursesForManagementOverview(true);
        assertThat(courses).isEmpty();
    }
}
