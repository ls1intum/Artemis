package de.tum.cit.aet.artemis.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.domain.FeatureKind;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsageCollector;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.notification.domain.CourseNotification;
import de.tum.cit.aet.artemis.notification.domain.NotificationChannelOption;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.CourseNotificationCategory;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.CourseNotificationDeliveryPolicy;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationPageableDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationParameterDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationWithStatusDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.CourseNotificationPayloadDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.ExerciseOpenForPracticePayloadDTO;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationParameterTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationTestRepository;

@ExtendWith(MockitoExtension.class)
class CourseNotificationServiceTest {

    private CourseNotificationService courseNotificationService;

    @Mock
    private CourseNotificationRegistryService courseNotificationRegistryService;

    @Mock
    private CourseNotificationSettingService courseNotificationSettingService;

    @Mock
    private CourseNotificationTestRepository courseNotificationRepository;

    @Mock
    private CourseNotificationParameterTestRepository courseNotificationParameterRepository;

    @Mock
    private UserCourseNotificationStatusService userCourseNotificationStatusService;

    @Mock
    private CourseNotificationWebappService webappService;

    @Mock
    private CourseNotificationPushService pushService;

    @Mock
    private CourseNotificationEmailService emailService;

    @Mock
    private FeatureUsageCollector featureUsageCollector;

    @BeforeEach
    void setUp() {
        courseNotificationService = new CourseNotificationService(courseNotificationRegistryService, courseNotificationSettingService, courseNotificationRepository,
                courseNotificationParameterRepository, userCourseNotificationStatusService, webappService, pushService, emailService, featureUsageCollector);
        // The channels report when delivery finished, so a mock has to hand back a completed one; lenient because most
        // tests here exercise a single channel.
        lenient().when(webappService.sendCourseNotification(any(CourseNotificationDTO.class), anyList())).thenReturn(CompletableFuture.completedFuture(null));
        lenient().when(pushService.sendCourseNotification(any(CourseNotificationDTO.class), anyList())).thenReturn(CompletableFuture.completedFuture(null));
        lenient().when(emailService.sendCourseNotification(any(CourseNotificationDTO.class), anyList())).thenReturn(CompletableFuture.completedFuture(null));
    }

    /**
     * The webapp and email channels are {@code @Async}, so returning from their send method means the work was submitted
     * and nothing more. Recording a success there reported every notification as delivered and held the error rate of
     * those two features at zero however badly delivery was actually going, which is the opposite of what an error rate
     * on a delivery channel is for.
     */
    @Test
    void shouldRecordAFailedAsynchronousDeliveryAsAFailure() {
        TestNotification notification = createTestNotification(NotificationChannelOption.WEBAPP);
        List<User> recipients = List.of(createTestUser(1L));
        when(courseNotificationSettingService.filterRecipientsBy(eq(notification), eq(toRecipientDTOs(recipients)), eq(NotificationChannelOption.WEBAPP), any()))
                .thenReturn(toRecipientDTOs(recipients));
        when(courseNotificationRepository.save(any())).thenReturn(createTestCourseNotificationEntity(1L));
        when(courseNotificationRegistryService.getNotificationIdentifier(any())).thenReturn((short) 1);
        when(webappService.sendCourseNotification(any(CourseNotificationDTO.class), anyList()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        courseNotificationService.sendCourseNotification(notification, recipients);

        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("notification"), eq("course-notification/webapp"), eq(UserFeature.NOTIFICATION_DELIVERY),
                eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(true), anyLong());
    }

    @Test
    void shouldRecordASuccessfulDeliveryAsASuccess() {
        TestNotification notification = createTestNotification(NotificationChannelOption.WEBAPP);
        List<User> recipients = List.of(createTestUser(1L));
        when(courseNotificationSettingService.filterRecipientsBy(eq(notification), eq(toRecipientDTOs(recipients)), eq(NotificationChannelOption.WEBAPP), any()))
                .thenReturn(toRecipientDTOs(recipients));
        when(courseNotificationRepository.save(any())).thenReturn(createTestCourseNotificationEntity(1L));
        when(courseNotificationRegistryService.getNotificationIdentifier(any())).thenReturn((short) 1);

        courseNotificationService.sendCourseNotification(notification, recipients);

        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("notification"), eq("course-notification/webapp"), eq(UserFeature.NOTIFICATION_DELIVERY),
                eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(false), anyLong());
    }

    @Test
    void shouldSendNotificationsToAllChannelsWhenMultipleChannelsSupported() {
        TestNotification notification = createTestNotification(NotificationChannelOption.WEBAPP, NotificationChannelOption.PUSH);
        List<User> allRecipients = List.of(createTestUser(1L), createTestUser(2L), createTestUser(3L), createTestUser(4L));
        List<User> webappRecipients = List.of(allRecipients.get(0), allRecipients.get(1));
        List<User> pushRecipients = List.of(allRecipients.get(1), allRecipients.get(2));

        when(courseNotificationSettingService.filterRecipientsBy(eq(notification), eq(toRecipientDTOs(allRecipients)), eq(NotificationChannelOption.WEBAPP), any()))
                .thenReturn(toRecipientDTOs(webappRecipients));
        when(courseNotificationSettingService.filterRecipientsBy(eq(notification), eq(toRecipientDTOs(allRecipients)), eq(NotificationChannelOption.PUSH), any()))
                .thenReturn(toRecipientDTOs(pushRecipients));
        when(courseNotificationRepository.save(any())).thenReturn(createTestCourseNotificationEntity(1L));
        when(courseNotificationRegistryService.getNotificationIdentifier(any())).thenReturn((short) 1);

        courseNotificationService.sendCourseNotification(notification, allRecipients);

        verify(webappService).sendCourseNotification(any(CourseNotificationDTO.class), eq(webappRecipients.stream().map(CourseNotificationRecipientDTO::from).toList()));
        verify(pushService).sendCourseNotification(any(CourseNotificationDTO.class), eq(pushRecipients.stream().map(CourseNotificationRecipientDTO::from).toList()));
        verify(emailService, never()).sendCourseNotification(any(CourseNotificationDTO.class), anyList());
        verify(courseNotificationSettingService).loadSettingsFor(123L, toRecipientDTOs(allRecipients));
        verify(courseNotificationSettingService).filterRecipientsBy(eq(notification), eq(toRecipientDTOs(allRecipients)), eq(NotificationChannelOption.WEBAPP), any());
        verify(courseNotificationSettingService).filterRecipientsBy(eq(notification), eq(toRecipientDTOs(allRecipients)), eq(NotificationChannelOption.PUSH), any());

        ArgumentCaptor<HashSet<Long>> notifiedUsersCaptor = ArgumentCaptor.forClass(HashSet.class);
        verify(userCourseNotificationStatusService).batchCreateStatusForUserIds(notifiedUsersCaptor.capture(), eq(1L), eq(123L));
        assertThat(notifiedUsersCaptor.getValue()).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void shouldNotDispatchWhenPersistingStatusesFails() {
        TestNotification notification = createTestNotification(NotificationChannelOption.WEBAPP);
        List<User> recipients = List.of(createTestUser(1L));
        when(courseNotificationSettingService.filterRecipientsBy(any(), any(), any(), any())).thenReturn(toRecipientDTOs(recipients));
        when(courseNotificationRepository.save(any())).thenReturn(createTestCourseNotificationEntity(1L));
        when(courseNotificationRegistryService.getNotificationIdentifier(any())).thenReturn((short) 1);
        doThrow(new IllegalStateException("database unavailable")).when(userCourseNotificationStatusService).batchCreateStatusForUserIds(Set.of(1L), 1L, 123L);

        assertThatThrownBy(() -> courseNotificationService.sendCourseNotification(notification, recipients)).isInstanceOf(IllegalStateException.class)
                .hasMessage("database unavailable");

        verifyNoInteractions(webappService, pushService, emailService, featureUsageCollector);
    }

    @Test
    void shouldKeepStatusesAndRecordSynchronousDeliveryFailure() {
        TestNotification notification = createTestNotification(NotificationChannelOption.WEBAPP);
        List<User> recipients = List.of(createTestUser(1L));
        when(courseNotificationSettingService.filterRecipientsBy(any(), any(), any(), any())).thenReturn(toRecipientDTOs(recipients));
        when(courseNotificationRepository.save(any())).thenReturn(createTestCourseNotificationEntity(1L));
        when(courseNotificationRegistryService.getNotificationIdentifier(any())).thenReturn((short) 1);
        when(webappService.sendCourseNotification(any(CourseNotificationDTO.class), anyList())).thenThrow(new IllegalStateException("dispatch rejected"));

        assertThatThrownBy(() -> courseNotificationService.sendCourseNotification(notification, recipients)).isInstanceOf(IllegalStateException.class)
                .hasMessage("dispatch rejected");

        verify(userCourseNotificationStatusService).batchCreateStatusForUserIds(Set.of(1L), 1L, 123L);
        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("notification"), eq("course-notification/webapp"), eq(UserFeature.NOTIFICATION_DELIVERY),
                eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(true), anyLong());
    }

    @Test
    void shouldCreateCourseNotificationWhenSending() {
        TestNotification notification = createTestNotification(NotificationChannelOption.WEBAPP);
        List<User> recipients = List.of(createTestUser(1L));

        when(courseNotificationSettingService.filterRecipientsBy(any(), any(), any(), any())).thenReturn(toRecipientDTOs(recipients));
        when(courseNotificationRepository.save(any())).thenReturn(createTestCourseNotificationEntity(1L));
        when(courseNotificationRegistryService.getNotificationIdentifier(any())).thenReturn((short) 1);

        courseNotificationService.sendCourseNotification(notification, recipients);

        ArgumentCaptor<CourseNotification> entityCaptor = ArgumentCaptor.forClass(CourseNotification.class);
        verify(courseNotificationRepository).save(entityCaptor.capture());

        CourseNotification savedEntity = entityCaptor.getValue();
        assertThat(savedEntity.getCourse().getId()).isEqualTo(123L);
        assertThat(savedEntity.getType()).isEqualTo((short) 1);
    }

    @Test
    void shouldReturnCourseNotificationsWhenRequested() {
        long courseId = 123L;
        long userId = 1L;
        Pageable pageable = Pageable.unpaged();

        CourseNotification entity = createTestCourseNotificationEntity(1L);
        PageImpl<CourseNotificationWithStatusDTO> page = new PageImpl<>(
                List.of(new CourseNotificationWithStatusDTO(3L, courseId, entity.getType(), entity.getCreationDate(), UserCourseNotificationStatusType.SEEN),
                        new CourseNotificationWithStatusDTO(2L, courseId, entity.getType(), entity.getCreationDate(), UserCourseNotificationStatusType.UNSEEN),
                        new CourseNotificationWithStatusDTO(1L, courseId, entity.getType(), entity.getCreationDate(), UserCourseNotificationStatusType.SEEN)));

        when(courseNotificationRepository.findCourseNotificationsByUserIdAndCourseIdAndStatusNotArchived(userId, courseId, pageable)).thenReturn(page);
        when(courseNotificationParameterRepository.findParametersByNotificationIds(List.of(3L, 2L, 1L)))
                .thenReturn(List.of(new CourseNotificationParameterDTO(1L, "courseTitle", "First"), new CourseNotificationParameterDTO(3L, "courseTitle", "Third"),
                        new CourseNotificationParameterDTO(1L, "courseIconUrl", "first.png")));
        when(courseNotificationRegistryService.getNotificationClass(any())).thenReturn((Class) TestNotification.class);

        CourseNotificationPageableDTO<CourseNotificationDTO> result = courseNotificationService.getCourseNotifications(pageable, courseId, userId);

        verify(courseNotificationParameterRepository).findParametersByNotificationIds(List.of(3L, 2L, 1L));
        assertThat(result.content()).extracting(CourseNotificationDTO::notificationId).containsExactly(3L, 2L, 1L);
        assertThat(result.content()).extracting(CourseNotificationDTO::courseTitle).containsExactly("Third", null, "First");
        assertThat(result.content()).extracting(CourseNotificationDTO::courseIconUrl).containsExactly(null, null, "first.png");
        assertThat(result.content()).allMatch(dto -> dto.notificationType().equals("testNotification") && dto.courseId() == courseId);
    }

    @Test
    void largeUnpagedInboxSplitsParameterLookupWithoutDroppingTheLastNotification() {
        var ids = LongStream.rangeClosed(1, 5001).boxed().toList();
        var entity = createTestCourseNotificationEntity(1L);
        var headers = ids.stream().map(id -> new CourseNotificationWithStatusDTO(id, 123L, entity.getType(), entity.getCreationDate(), UserCourseNotificationStatusType.SEEN))
                .toList();
        when(courseNotificationRepository.findCourseNotificationsByUserIdAndCourseIdAndStatusNotArchived(1L, 123L, Pageable.unpaged())).thenReturn(new PageImpl<>(headers));
        when(courseNotificationRegistryService.getNotificationClass(any())).thenReturn((Class) TestNotification.class);
        when(courseNotificationParameterRepository.findParametersByNotificationIds(ids.subList(0, 5000)))
                .thenReturn(List.of(new CourseNotificationParameterDTO(5000L, "courseTitle", "First batch")));
        when(courseNotificationParameterRepository.findParametersByNotificationIds(List.of(5001L)))
                .thenReturn(List.of(new CourseNotificationParameterDTO(5001L, "courseTitle", "Last batch")));

        var content = courseNotificationService.getCourseNotifications(Pageable.unpaged(), 123L, 1L).content();

        assertThat(content).hasSize(5001);
        assertThat(content.get(4999).courseTitle()).isEqualTo("First batch");
        assertThat(content.getLast().courseTitle()).isEqualTo("Last batch");
    }

    @Test
    void emptyPageSkipsParameterLookup() {
        when(courseNotificationRepository.findCourseNotificationsByUserIdAndCourseIdAndStatusNotArchived(1L, 123L, Pageable.unpaged())).thenReturn(Page.empty());

        assertThat(courseNotificationService.getCourseNotifications(Pageable.unpaged(), 123L, 1L).content()).isEmpty();
        verifyNoInteractions(courseNotificationParameterRepository);
    }

    private User createTestUser(Long id) {
        User user = new User();
        user.setId(id);
        user.setLogin("user" + id);
        return user;
    }

    private TestNotification createTestNotification(NotificationChannelOption... supportedChannels) {
        return new TestNotification(1L, 123L, ZonedDateTime.now(), new HashMap<>(Map.of("key1", "val1", "key2", "val2")), supportedChannels);
    }

    private CourseNotification createTestCourseNotificationEntity(Long id) {
        Course course = new Course();
        course.setId(123L);

        CourseNotification entity = new CourseNotification();
        entity.setId(id);
        entity.setCourse(course);
        entity.setType((short) 1);
        entity.setCreationDate(ZonedDateTime.now());
        entity.setDeletionDate(ZonedDateTime.now().plusDays(7));

        return entity;
    }

    static class TestNotification extends de.tum.cit.aet.artemis.notification.domain.course_notifications.CourseNotification {

        final Set<NotificationChannelOption> supportedChannels;

        @SuppressWarnings("unused")
        // This constructor is needed for the test case shouldReturnCourseNotificationsWhenRequested (using reflection)
        TestNotification(Long notificationId, Long courseId, ZonedDateTime creationDate, Map<String, String> parameters) {
            super(notificationId, courseId, creationDate, parameters);
            this.supportedChannels = Set.of(NotificationChannelOption.WEBAPP);
        }

        TestNotification(Long notificationId, Long courseId, ZonedDateTime creationDate, Map<String, String> parameters, NotificationChannelOption... supportedChannels) {
            super(notificationId, courseId, creationDate, parameters);
            this.supportedChannels = new HashSet<>(Arrays.asList(supportedChannels));
        }

        @Override
        public String getReadableNotificationType() {
            return "testNotification";
        }

        @Override
        protected CourseNotificationDeliveryPolicy getDeliveryPolicy() {
            return CourseNotificationDeliveryPolicy.GENERAL;
        }

        @Override
        public CourseNotificationCategory getCourseNotificationCategory() {
            return CourseNotificationCategory.GENERAL;
        }

        @Override
        public List<NotificationChannelOption> getSupportedChannels() {
            return supportedChannels.stream().toList();
        }

        @Override
        public String getRelativeWebAppUrl() {
            return "/";
        }

        @Override
        public Duration getCleanupDuration() {
            return Duration.ofDays(30);
        }

        @Override
        public CourseNotificationPayloadDTO payload() {
            return new ExerciseOpenForPracticePayloadDTO(1L, "Test Exercise");
        }
    }

    private static List<CourseNotificationRecipientDTO> toRecipientDTOs(List<User> recipients) {
        return recipients.stream().map(CourseNotificationRecipientDTO::from).toList();
    }

}
