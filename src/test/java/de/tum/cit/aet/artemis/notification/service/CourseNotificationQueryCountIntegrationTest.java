package de.tum.cit.aet.artemis.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.notification.domain.CourseNotification;
import de.tum.cit.aet.artemis.notification.domain.CourseNotificationParameter;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatus;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ExerciseUpdatedNotification;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO;
import de.tum.cit.aet.artemis.notification.dto.NotificationSettingsUserDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.ExerciseUpdatedPayloadDTO;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationParameterTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.UserCourseNotificationStatusTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

/**
 * Sending a course notification is part of the request that edits an exercise, so what it costs in database round trips
 * is paid by the person editing. The rows it writes have identifiers the application assigns, which made Spring Data load
 * every row before inserting it, one select per recipient and per parameter.
 */
class CourseNotificationQueryCountIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "cnquerycount";

    private static final int RECIPIENTS = 30;

    /**
     * What sending costs however many people receive it: the notification and its parameters, the settings of the recipients, and the status rows, which are inserted
     * in batches. A query per recipient would exceed it several times over.
     */
    private static final int QUERIES_INDEPENDENT_OF_THE_RECIPIENTS = 12;

    @Autowired
    private CourseNotificationService courseNotificationService;

    @Autowired
    private UserCourseNotificationStatusTestRepository userCourseNotificationStatusRepository;

    @Autowired
    private CourseNotificationTestRepository notificationRepository;

    @Autowired
    private CourseNotificationParameterTestRepository parameterRepository;

    @Autowired
    private CourseNotificationRegistryService registry;

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void oneParameterQueryPerPagePreservesOrderStatusAndPayload() {
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 0);
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        User viewer = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        User other = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        for (int i = 1; i <= 12; i++) {
            saveNotification(course, viewer, UserCourseNotificationStatusType.UNSEEN, i);
        }
        var latest = saveNotification(course, viewer, UserCourseNotificationStatusType.SEEN, 13);
        saveNotification(course, viewer, UserCourseNotificationStatusType.ARCHIVED, 14);
        saveNotification(course, other, UserCourseNotificationStatusType.UNSEEN, 15);
        saveNotification(courseUtilService.createCourse(), viewer, UserCourseNotificationStatusType.UNSEEN, 16);

        // A full page needs one content query, one count and one parameter query.
        var first = assertThatDb(() -> courseNotificationService.getCourseNotifications(PageRequest.of(0, 10), course.getId(), viewer.getId())).hasBeenCalledTimes(3);
        assertThat(first.totalElements()).isEqualTo(13);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.content()).hasSize(10);
        assertThat(first.content().getFirst().notificationId()).isEqualTo(latest.getId());
        assertThat(first.content().getFirst().status()).isEqualTo(UserCourseNotificationStatusType.SEEN);
        assertThat(first.content().getLast().status()).isEqualTo(UserCourseNotificationStatusType.UNSEEN);
        for (int i = 0; i < first.content().size(); i++) {
            int number = 13 - i;
            assertThat(first.content().get(i).payload()).isEqualTo(new ExerciseUpdatedPayloadDTO((long) number, "Exercise " + number, null, null, null, null));
        }

        var last = assertThatDb(() -> courseNotificationService.getCourseNotifications(PageRequest.of(1, 10), course.getId(), viewer.getId())).hasBeenCalledAtMostTimes(3);
        assertThat(last.totalElements()).isEqualTo(13);
        assertThat(last.content()).extracting(CourseNotificationDTO::relativeWebAppUrl).containsExactly("/courses/" + course.getId() + "/exercises/3",
                "/courses/" + course.getId() + "/exercises/2", "/courses/" + course.getId() + "/exercises/1");
    }

    private CourseNotification saveNotification(Course course, User user, UserCourseNotificationStatusType status, int number) {
        var type = registry.getNotificationIdentifier(ExerciseUpdatedNotification.class);
        var notification = notificationRepository.save(new CourseNotification(course, type, ZonedDateTime.now(), ZonedDateTime.now().plusDays(1)));
        parameterRepository.saveAll(List.of(new CourseNotificationParameter(notification, "exerciseId", Integer.toString(number)),
                new CourseNotificationParameter(notification, "exerciseTitle", "Exercise " + number)));
        userCourseNotificationStatusRepository.save(new UserCourseNotificationStatus(notification, user, status));
        return notification;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void projectedRecipientsRespectMembershipAndKeepTestAccountDefaults() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        student.setTestUser(true);
        userTestRepository.save(student);
        var deleted = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        deleted.setDeleted(true);
        userTestRepository.save(deleted);
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        userUtilService.enrollUserInCourse(instructor, course, CourseRole.EDITOR);
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var editor = userUtilService.getUserByLogin(TEST_PREFIX + "editor1");
        userUtilService.addStudentToCourse(TEST_PREFIX + "outside", courseUtilService.createCourse());

        var recipients = assertThatDb(() -> userTestRepository.findAllCourseNotificationRecipients(course.getId())).hasBeenCalledTimes(1);
        assertThat(recipients).containsExactlyInAnyOrder(CourseNotificationRecipientDTO.from(student), CourseNotificationRecipientDTO.from(instructor),
                CourseNotificationRecipientDTO.from(tutor), CourseNotificationRecipientDTO.from(editor));
        var staff = assertThatDb(() -> userTestRepository.findCourseNotificationRecipients(course.getId(), Set.of(CourseRole.EDITOR, CourseRole.INSTRUCTOR))).hasBeenCalledTimes(1);
        assertThat(staff).containsExactlyInAnyOrder(CourseNotificationRecipientDTO.from(instructor), CourseNotificationRecipientDTO.from(editor));
        assertThat(userTestRepository.findCourseNotificationRecipients(course.getId(), Set.of(CourseRole.STUDENT))).containsExactly(CourseNotificationRecipientDTO.from(student));
        assertThat(assertThatDb(userTestRepository::getCurrentNotificationSettingsUser).hasBeenCalledTimes(1)).isEqualTo(new NotificationSettingsUserDTO(student.getId(), true));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void sendingToManyRecipientsDoesNotCostAQueryPerRecipient() {
        userUtilService.addUsers(TEST_PREFIX, RECIPIENTS, 0, 0, 0);
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        List<User> recipients = IntStream.rangeClosed(1, RECIPIENTS).mapToObj(i -> userUtilService.getUserByLogin(TEST_PREFIX + "student" + i)).toList();
        var notification = new ExerciseUpdatedNotification(course.getId(), course.getTitle(), course.getCourseIcon(), 1L, "Exercise", null, null, "text", null);

        assertThatDb(() -> {
            courseNotificationService.sendCourseNotification(notification, recipients);
            return null;
        }).hasBeenCalledAtMostTimes(QUERIES_INDEPENDENT_OF_THE_RECIPIENTS);

        // every recipient has exactly one status for this notification, which other rows in the table cannot satisfy
        assertThat(userCourseNotificationStatusRepository.findAllByCourseNotificationId(notification.notificationId)).extracting(status -> status.getUser().getId())
                .containsExactlyInAnyOrderElementsOf(recipients.stream().map(User::getId).toList());
    }
}
