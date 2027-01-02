package de.tum.cit.aet.artemis.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.notification.domain.CourseNotification;
import de.tum.cit.aet.artemis.notification.domain.CourseNotificationParameter;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatus;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationParameterTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.UserCourseNotificationStatusTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class CourseNotificationDeletionIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "cndeletion";

    @Autowired
    private CourseNotificationTestRepository courseNotificationRepository;

    @Autowired
    private CourseNotificationParameterTestRepository courseNotificationParameterRepository;

    @Autowired
    private UserCourseNotificationStatusTestRepository userCourseNotificationStatusRepository;

    private User user;

    private Course course;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
    }

    @Test
    void deletesExpiredNotificationsWithTheirParametersAndStatus() {
        // Far in the past, because the query is not limited to a course and other tests store notifications that expire now.
        var cutoff = ZonedDateTime.now().minusYears(5);
        var expired = createNotification(course, cutoff.minusDays(1));
        var current = createNotification(course, cutoff.plusDays(1));

        assertThat(courseNotificationRepository.deleteAllByDeletionDateBefore(cutoff)).isEqualTo(1);

        assertDeleted(expired);
        assertStored(current);
    }

    @Test
    void deletesNotificationsOfTheCourseWithTheirParametersAndStatus() {
        var deleted = createNotification(course, ZonedDateTime.now().plusDays(1));
        var ofOtherCourse = createNotification(courseUtilService.createEnrolledCourse(TEST_PREFIX), ZonedDateTime.now().plusDays(1));

        courseNotificationRepository.deleteAllByCourseId(course.getId());

        assertDeleted(deleted);
        assertStored(ofOtherCourse);
    }

    private record StoredNotification(long id, CourseNotificationParameter parameter) {
    }

    private StoredNotification createNotification(Course courseOfNotification, ZonedDateTime deletionDate) {
        var notification = courseNotificationRepository.save(new CourseNotification(courseOfNotification, (short) 1, ZonedDateTime.now(), deletionDate));
        var parameter = courseNotificationParameterRepository.save(new CourseNotificationParameter(notification, "key", "value"));
        userCourseNotificationStatusRepository.save(new UserCourseNotificationStatus(notification, user, UserCourseNotificationStatusType.UNSEEN));
        return new StoredNotification(notification.getId(), parameter);
    }

    private void assertDeleted(StoredNotification notification) {
        assertThat(courseNotificationRepository.existsById(notification.id())).isFalse();
        assertThat(hasParameter(notification)).as("the parameters are deleted with the notification").isFalse();
        assertThat(userCourseNotificationStatusRepository.findByCourseNotificationId(notification.id())).as("the status is deleted with the notification").isNull();
    }

    private void assertStored(StoredNotification notification) {
        assertThat(courseNotificationRepository.existsById(notification.id())).isTrue();
        assertThat(hasParameter(notification)).isTrue();
        assertThat(userCourseNotificationStatusRepository.findByCourseNotificationId(notification.id())).isNotNull();
    }

    private boolean hasParameter(StoredNotification notification) {
        return courseNotificationParameterRepository.findAll().stream().anyMatch(parameter -> notification.id() == parameter.getCourseNotification().getId());
    }
}
