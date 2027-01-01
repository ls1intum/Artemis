package de.tum.cit.aet.artemis.core.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseForEnrollmentDTO;
import de.tum.cit.aet.artemis.course.service.CourseAccessService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class CourseAccessServiceTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courseAccessservice";

    @Autowired
    private CourseAccessService courseAccessService;

    @Autowired
    private CourseTestRepository courseRepository;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFindEnrollableForStudent() {
        var enrollmentDisabled = courseUtilService.createCourse();
        enrollmentDisabled.setEnrollmentEnabled(false);
        courseRepository.save(enrollmentDisabled);

        var enrollmentEnabledNotActivePast = courseUtilService.createCourse();
        setEnrollmentConfiguration(enrollmentEnabledNotActivePast, ZonedDateTime.now().minusDays(7), ZonedDateTime.now().minusDays(5));
        courseRepository.save(enrollmentEnabledNotActivePast);

        var enrollmentEnabledNotActiveFuture = courseUtilService.createCourse();
        setEnrollmentConfiguration(enrollmentEnabledNotActiveFuture, ZonedDateTime.now().plusDays(5), ZonedDateTime.now().plusDays(7));
        courseRepository.save(enrollmentEnabledNotActiveFuture);

        String student = TEST_PREFIX + "student1";

        var courses = courseAccessService.findAllEnrollableForUser(student);
        assertThat(courses).extracting(CourseForEnrollmentDTO::id).doesNotContain(enrollmentDisabled.getId(), enrollmentEnabledNotActivePast.getId(),
                enrollmentEnabledNotActiveFuture.getId());

        var enrollmentEnabledAndActive = courseUtilService.createCourse();
        setEnrollmentConfiguration(enrollmentEnabledAndActive, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().plusDays(5));
        courseRepository.save(enrollmentEnabledAndActive);

        courses = courseAccessService.findAllEnrollableForUser(student);
        assertThat(courses).extracting(CourseForEnrollmentDTO::id).contains(enrollmentEnabledAndActive.getId());
    }

    private void setEnrollmentConfiguration(Course course, ZonedDateTime start, ZonedDateTime end) {
        course.setEnrollmentEnabled(true);
        course.setEnrollmentStartDate(start);
        course.setEnrollmentEndDate(end);
    }
}
