package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseLinksDTO;
import de.tum.cit.aet.artemis.course.dto.SetPreviousCourseDTO;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class CourseLinkIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courselinkrest";

    private static final ZonedDateTime FIXED_START = ZonedDateTime.parse("2026-01-01T00:00:00Z");

    @Autowired
    private RequestUtilService request;

    @Autowired
    private CourseTestRepository courseRepository;

    private Course previous;

    private Course course;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        previous = createCourse(FIXED_START.minusYears(1), false);
        course = createCourse(FIXED_START, false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void setPreviousCourse_asInstructor_returnsLinks() throws Exception {
        CourseLinksDTO links = request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.OK);

        assertThat(links.previousCourseId()).isEqualTo(previous.getId());
        assertThat(links.seriesId()).isNotNull();
        assertThat(courseRepository.findByIdElseThrow(previous.getId()).getSeriesId()).isEqualTo(links.seriesId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void setPreviousCourse_asTutor_isForbidden() throws Exception {
        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.FORBIDDEN);

        assertThat(courseRepository.findByIdElseThrow(course.getId()).getSeriesId()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void setPreviousCourse_withTestCourse_isRejected() throws Exception {
        Course testCourse = createCourse(FIXED_START, true);

        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(testCourse.getId()), CourseLinksDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void setPreviousCourse_withNull_removesTheLink() throws Exception {
        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.OK);

        CourseLinksDTO links = request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(null), CourseLinksDTO.class, HttpStatus.OK);

        assertThat(links.seriesId()).isNull();
        assertThat(links.previousCourseId()).isNull();
        assertThat(courseRepository.findByIdElseThrow(course.getId()).getSeriesId()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getLinks_asInstructor_returnsTheLinks() throws Exception {
        request.putWithResponseBody(previousCourseUrl(), new SetPreviousCourseDTO(previous.getId()), CourseLinksDTO.class, HttpStatus.OK);

        CourseLinksDTO links = request.get("/api/course/courses/" + course.getId() + "/links", HttpStatus.OK, CourseLinksDTO.class);

        assertThat(links.previousCourseId()).isEqualTo(previous.getId());
        assertThat(links.mainCourseId()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getLinks_asStudent_isForbidden() throws Exception {
        request.get("/api/course/courses/" + course.getId() + "/links", HttpStatus.FORBIDDEN, CourseLinksDTO.class);
    }

    private String previousCourseUrl() {
        return "/api/course/courses/" + course.getId() + "/previous-course";
    }

    private Course createCourse(ZonedDateTime startDate, boolean testCourse) {
        Course newCourse = courseUtilService.createCourse();
        newCourse.setStartDate(startDate);
        newCourse.setTestCourse(testCourse);
        newCourse = courseRepository.save(newCourse);
        // The roles are written last: saving a course that was read before would remove them again.
        userUtilService.enrollPrefixedUsersInCourse(newCourse, TEST_PREFIX);
        return newCourse;
    }
}
