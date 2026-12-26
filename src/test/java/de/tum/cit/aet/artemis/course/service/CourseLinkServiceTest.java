package de.tum.cit.aet.artemis.course.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZonedDateTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseLinksDTO;
import de.tum.cit.aet.artemis.course.repository.CourseSeriesRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class CourseLinkServiceTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courselinkservice";

    private static final ZonedDateTime FIXED_START = ZonedDateTime.parse("2026-01-01T00:00:00Z");

    @Autowired
    private CourseLinkService courseLinkService;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private CourseSeriesRepository courseSeriesRepository;

    private User instructor;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
    }

    @Test
    void setPreviousCourse_withoutSeries_createsSeriesTitledLikePrevious() {
        Course previous = createCourse("Introduction to Testing", false, FIXED_START.minusYears(1));
        Course course = createCourse("Introduction to Testing 2", false, FIXED_START);

        courseLinkService.setPreviousCourse(course, previous, instructor);

        Course reloadedPrevious = courseRepository.findByIdElseThrow(previous.getId());
        Course reloadedCourse = courseRepository.findByIdElseThrow(course.getId());
        assertThat(reloadedPrevious.getSeriesId()).isNotNull().isEqualTo(reloadedCourse.getSeriesId());
        assertThat(courseSeriesRepository.findById(reloadedCourse.getSeriesId()).orElseThrow().getTitle()).isEqualTo("Introduction to Testing");
    }

    @Test
    void setPreviousCourse_withSeries_joinsIt() {
        Course first = createCourse("First", false, FIXED_START.minusYears(2));
        Course second = createCourse("Second", false, FIXED_START.minusYears(1));
        Course third = createCourse("Third", false, FIXED_START);
        courseLinkService.setPreviousCourse(second, first, instructor);

        courseLinkService.setPreviousCourse(third, courseRepository.findByIdElseThrow(second.getId()), instructor);

        Long seriesId = courseRepository.findByIdElseThrow(first.getId()).getSeriesId();
        assertThat(courseRepository.findAllBySeriesId(seriesId)).extracting(Course::getId).containsExactlyInAnyOrder(first.getId(), second.getId(), third.getId());
    }

    @Test
    void setPreviousCourse_toItself_isRejected() {
        Course course = createCourse("Itself", false, FIXED_START);

        assertThatThrownBy(() -> courseLinkService.setPreviousCourse(course, course, instructor)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkSelf");
    }

    @Test
    void setPreviousCourse_ofTestCourse_isRejected() {
        Course testCourse = createCourse("Test course", true, FIXED_START);
        Course previous = createCourse("Previous", false, FIXED_START.minusYears(1));

        assertThatThrownBy(() -> courseLinkService.setPreviousCourse(testCourse, previous, instructor)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkTestCourse");
        assertThatThrownBy(() -> courseLinkService.setPreviousCourse(previous, testCourse, instructor)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkTestCourse");
    }

    @Test
    void setPreviousCourse_ofCourseThatTurnedIntoTestCourseMeanwhile_isRejectedAndLeavesNoSeries() {
        Course course = createCourse("Course", false, FIXED_START);
        Course previous = createCourse("Previous", false, FIXED_START.minusYears(1));
        // the caller loaded both courses before another request turned the previous one into a test course
        Course staleCopyOfPrevious = courseRepository.findByIdElseThrow(previous.getId());
        previous.setTestCourse(true);
        courseRepository.save(previous);

        assertThatThrownBy(() -> courseLinkService.setPreviousCourse(course, staleCopyOfPrevious, instructor)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkTestCourse");

        assertThat(courseRepository.findByIdElseThrow(course.getId()).getSeriesId()).isNull();
        assertThat(courseRepository.findByIdElseThrow(previous.getId()).getSeriesId()).isNull();
    }

    @Test
    void setPreviousCourse_ofCourseThatDoesNotStartEarlier_isRejected() {
        Course course = createCourse("Current", false, FIXED_START);
        Course later = createCourse("Later", false, FIXED_START.plusYears(1));
        Course sameStart = createCourse("Same start", false, FIXED_START);

        assertThatThrownBy(() -> courseLinkService.setPreviousCourse(course, later, instructor)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkPreviousNotEarlier");
        assertThatThrownBy(() -> courseLinkService.setPreviousCourse(course, sameStart, instructor)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkPreviousNotEarlier");
        assertThat(courseRepository.findByIdElseThrow(course.getId()).getSeriesId()).isNull();
    }

    @Test
    void setPreviousCourse_withoutInstructorRoleInPrevious_isForbidden() {
        Course previous = courseUtilService.createCourse();
        Course course = createCourse("Mine", false, FIXED_START);

        assertThatThrownBy(() -> courseLinkService.setPreviousCourse(course, previous, instructor)).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    void setPreviousCourse_whenAlreadyInOtherSeries_isRejected() {
        Course a = createCourse("A", false, FIXED_START.minusYears(2));
        Course b = createCourse("B", false, FIXED_START.minusYears(1));
        Course c = createCourse("C", false, FIXED_START);
        Course d = createCourse("D", false, FIXED_START.plusYears(1));
        courseLinkService.setPreviousCourse(b, a, instructor);
        courseLinkService.setPreviousCourse(d, c, instructor);

        Course reloadedD = courseRepository.findByIdElseThrow(d.getId());
        Course reloadedB = courseRepository.findByIdElseThrow(b.getId());

        assertThatThrownBy(() -> courseLinkService.setPreviousCourse(reloadedD, reloadedB, instructor)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkDifferentSeries");
    }

    @Test
    void joinSeriesOf_concurrentlyWithTheSamePreviousCourse_putsAllCoursesIntoOneSeries() {
        for (int round = 0; round < 5; round++) {
            Course previous = createCourse("Previous " + round, false, FIXED_START.minusYears(1));
            Course first = createCourse("First " + round, false, FIXED_START);
            Course second = createCourse("Second " + round, false, FIXED_START.plusYears(1));
            CountDownLatch start = new CountDownLatch(1);

            CompletableFuture<Void> firstLink = CompletableFuture.runAsync(() -> {
                awaitStart(start);
                courseLinkService.joinSeriesOf(first, previous);
            });
            CompletableFuture<Void> secondLink = CompletableFuture.runAsync(() -> {
                awaitStart(start);
                courseLinkService.joinSeriesOf(second, previous);
            });
            start.countDown();
            CompletableFuture.allOf(firstLink, secondLink).join();

            Long seriesId = courseRepository.findByIdElseThrow(previous.getId()).getSeriesId();
            assertThat(seriesId).isNotNull();
            assertThat(courseRepository.findAllBySeriesId(seriesId)).extracting(Course::getId).containsExactlyInAnyOrder(previous.getId(), first.getId(), second.getId());
        }
    }

    @Test
    void removeFromSeries_ofLastMember_deletesSeries() {
        Course previous = createCourse("Previous", false, FIXED_START.minusYears(1));
        Course course = createCourse("Current", false, FIXED_START);
        courseLinkService.setPreviousCourse(course, previous, instructor);
        Long seriesId = courseRepository.findByIdElseThrow(course.getId()).getSeriesId();

        courseLinkService.removeFromSeries(courseRepository.findByIdElseThrow(course.getId()));
        assertThat(courseSeriesRepository.existsById(seriesId)).isTrue();
        courseLinkService.removeFromSeries(courseRepository.findByIdElseThrow(previous.getId()));

        assertThat(courseSeriesRepository.existsById(seriesId)).isFalse();
        assertThat(courseRepository.findByIdElseThrow(course.getId()).getSeriesId()).isNull();
    }

    @Test
    void setMainCourse_withTestCourseAsMain_isRejected() {
        Course testCourse = createCourse("Test", true, FIXED_START);
        Course otherTestCourse = createCourse("Other test", true, FIXED_START);

        assertThatThrownBy(() -> courseLinkService.setMainCourse(testCourse, otherTestCourse)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkMainCourseIsTestCourse");
    }

    @Test
    void setMainCourse_onNormalCourse_isRejected() {
        Course course = createCourse("Normal", false, FIXED_START);
        Course main = createCourse("Main", false, FIXED_START);

        assertThatThrownBy(() -> courseLinkService.setMainCourse(course, main)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkNotATestCourse");
    }

    @Test
    void setMainCourse_ofTestCourseThatTurnedIntoRegularCourseMeanwhile_isRejectedAndStoresNoLink() {
        Course testCourse = createCourse("Test", true, FIXED_START);
        Course main = createCourse("Main", false, FIXED_START);
        // the caller loaded the test course before another request turned it into a regular course
        Course staleCopyOfTestCourse = courseRepository.findByIdElseThrow(testCourse.getId());
        testCourse.setTestCourse(false);
        courseRepository.save(testCourse);

        assertThatThrownBy(() -> courseLinkService.setMainCourse(staleCopyOfTestCourse, main)).isInstanceOf(BadRequestAlertException.class).extracting("errorKey")
                .isEqualTo("courseLinkNotATestCourse");

        assertThat(courseRepository.findByIdElseThrow(testCourse.getId()).getMainCourseId()).isNull();
    }

    @Test
    void setMainCourse_ofTestCourseThatNoLongerExists_isRejected() {
        Course testCourse = createCourse("Test", true, FIXED_START);
        Course main = createCourse("Main", false, FIXED_START);
        courseRepository.deleteById(testCourse.getId());

        assertThatThrownBy(() -> courseLinkService.setMainCourse(testCourse, main)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void setMainCourse_linksTestCourse() {
        Course testCourse = createCourse("Test", true, FIXED_START);
        Course main = createCourse("Main", false, FIXED_START);

        courseLinkService.setMainCourse(testCourse, main);

        assertThat(courseRepository.findByIdElseThrow(testCourse.getId()).getMainCourseId()).isEqualTo(main.getId());
        assertThat(courseLinkService.getLinks(courseRepository.findByIdElseThrow(testCourse.getId()))).isEqualTo(new CourseLinksDTO(null, main.getId(), null));
    }

    @Test
    void getLinks_returnsDerivedPreviousCourseId() {
        Course previous = createCourse("Previous", false, FIXED_START.minusYears(1));
        Course course = createCourse("Current", false, FIXED_START);
        courseLinkService.setPreviousCourse(course, previous, instructor);

        CourseLinksDTO links = courseLinkService.getLinks(courseRepository.findByIdElseThrow(course.getId()));

        assertThat(links.previousCourseId()).isEqualTo(previous.getId());
        assertThat(links.seriesId()).isNotNull();
        assertThat(links.mainCourseId()).isNull();
        assertThat(courseLinkService.getLinks(courseRepository.findByIdElseThrow(previous.getId())).previousCourseId()).isNull();
    }

    private static void awaitStart(CountDownLatch start) {
        try {
            start.await();
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private Course createCourse(String title, boolean testCourse, ZonedDateTime startDate) {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setTitle(title);
        course.setTestCourse(testCourse);
        course.setStartDate(startDate);
        return courseRepository.save(course);
    }
}
