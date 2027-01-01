package de.tum.cit.aet.artemis.notification.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketUserDestination;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.CourseNotificationCategory;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.ExerciseOpenForPracticePayloadDTO;

@ExtendWith(MockitoExtension.class)
class CourseNotificationWebappServiceTest {

    private CourseNotificationWebappService courseNotificationWebappService;

    @Mock
    private WebsocketMessagingService websocketMessagingService;

    private static final String WEBSOCKET_TOPIC_PREFIX = "/topic/notification/";

    private static final String WEBSOCKET_BROADCAST_TOPIC_PREFIX = "/topic/notification/all";

    @BeforeEach
    void setUp() {
        courseNotificationWebappService = new CourseNotificationWebappService(websocketMessagingService, Runnable::run);
    }

    /**
     * The channel's future is what the feature usage analysis reads as the delivery outcome, so it has to wait for the
     * websocket sends rather than for having started them. Discarding the nested futures completed it immediately, and a
     * broker failure arriving afterwards was recorded as a successful delivery with dispatch-only latency.
     */
    @Test
    void shouldCompleteExceptionallyWhenANestedSendFailsAfterDispatch() {
        CourseNotificationDTO notification = createTestNotification(123L);
        List<CourseNotificationRecipientDTO> recipients = List.of(createTestUser(1L, "user1"));
        var brokerFailure = new CompletableFuture<Void>();
        // Two sends per recipient: the course-specific topic and the broadcast topic.
        when(websocketMessagingService.sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any())).thenReturn(CompletableFuture.completedFuture(null),
                brokerFailure);

        CompletableFuture<Void> delivery = ReflectionTestUtils.invokeMethod(courseNotificationWebappService, "sendCourseNotification", notification, recipients);

        // still open, because the last send has not finished: completing early is exactly the defect
        assertThat(delivery).isNotDone();
        brokerFailure.completeExceptionally(new IllegalStateException("the broker went away"));
        assertThat(delivery).isCompletedExceptionally();
    }

    /**
     * The sends run on the same executor as the delivery. A thread that waits for them can therefore block the executor forever: with one thread it happens with the first
     * notification, with more threads as soon as all of them deliver a notification at the same time.
     */
    @Test
    void shouldNotBlockTheThreadThatItsOwnSendsNeed() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setDaemon(true);
        var broker = mock(SimpMessageSendingOperations.class);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles(PROFILE_CORE);
            context.registerBean("taskExecutor", ThreadPoolTaskExecutor.class, () -> executor);
            context.registerBean(SimpMessageSendingOperations.class, () -> broker);
            context.register(AsyncTestConfiguration.class, WebsocketMessagingService.class, CourseNotificationWebappService.class);
            context.refresh();

            var delivery = context.getBean(CourseNotificationWebappService.class).sendCourseNotification(createTestNotification(123L), List.of(createTestUser(1L, "user1")));

            assertThat(delivery).succeedsWithin(Duration.ofSeconds(10));
            verify(broker, times(2)).convertAndSendToUser(eq("user1"), anyString(), any());
        }
    }

    @EnableAsync(proxyTargetClass = true)
    static class AsyncTestConfiguration {
    }

    @Test
    void shouldCompleteNormallyWhenEverySendSucceeds() {
        mockSuccessfulWebsocketDelivery();
        CourseNotificationDTO notification = createTestNotification(123L);
        List<CourseNotificationRecipientDTO> recipients = List.of(createTestUser(1L, "user1"));

        CompletableFuture<Void> delivery = ReflectionTestUtils.invokeMethod(courseNotificationWebappService, "sendCourseNotification", notification, recipients);

        assertThat(delivery).isCompletedWithValue(null);
    }

    @Test
    void shouldSendNotificationToEachRecipientWhenMultipleRecipientsProvided() {
        mockSuccessfulWebsocketDelivery();
        CourseNotificationDTO notification = createTestNotification(123L);
        List<CourseNotificationRecipientDTO> recipients = List.of(createTestUser(1L, "user1"), createTestUser(2L, "user2"), createTestUser(3L, "user3"));

        ReflectionTestUtils.invokeMethod(courseNotificationWebappService, "sendCourseNotification", notification, recipients);

        verify(websocketMessagingService, times(1)).sendMessageToUser(eq("user1"), userTopic(WEBSOCKET_TOPIC_PREFIX + "123"), eq(notification));
        verify(websocketMessagingService, times(1)).sendMessageToUser(eq("user2"), userTopic(WEBSOCKET_TOPIC_PREFIX + "123"), eq(notification));
        verify(websocketMessagingService, times(1)).sendMessageToUser(eq("user3"), userTopic(WEBSOCKET_TOPIC_PREFIX + "123"), eq(notification));
        verify(websocketMessagingService, times(1)).sendMessageToUser(eq("user1"), userTopic(WEBSOCKET_BROADCAST_TOPIC_PREFIX), eq(notification));
        verify(websocketMessagingService, times(1)).sendMessageToUser(eq("user2"), userTopic(WEBSOCKET_BROADCAST_TOPIC_PREFIX), eq(notification));
        verify(websocketMessagingService, times(1)).sendMessageToUser(eq("user3"), userTopic(WEBSOCKET_BROADCAST_TOPIC_PREFIX), eq(notification));
        // Exactly two sends per recipient: the retired /topic/communication/notification/ mirrors must not come back.
        verify(websocketMessagingService, times(6)).sendMessageToUser(any(), any(), any());
    }

    @Test
    void shouldNotSendMessagesWhenRecipientListIsEmpty() {
        CourseNotificationDTO notification = createTestNotification(123L);
        List<CourseNotificationRecipientDTO> emptyRecipients = List.of();

        ReflectionTestUtils.invokeMethod(courseNotificationWebappService, "sendCourseNotification", notification, emptyRecipients);

        verify(websocketMessagingService, times(0)).sendMessageToUser(any(), any(), any());
    }

    @Test
    void shouldSendToCorrectTopicWhenCourseIdProvided() {
        mockSuccessfulWebsocketDelivery();
        long courseId = 456L;
        CourseNotificationDTO notification = createTestNotification(courseId);
        var user = createTestUser(1L, "testuser");

        ReflectionTestUtils.invokeMethod(courseNotificationWebappService, "sendCourseNotification", notification, List.of(user));

        verify(websocketMessagingService, times(1)).sendMessageToUser(eq("testuser"), userTopic(WEBSOCKET_TOPIC_PREFIX + "456"), eq(notification));
        verify(websocketMessagingService, times(1)).sendMessageToUser(eq("testuser"), userTopic(WEBSOCKET_BROADCAST_TOPIC_PREFIX), eq(notification));
        verify(websocketMessagingService, times(2)).sendMessageToUser(any(), any(), any());
    }

    @Test
    void twoCoursesDeliverOnlyToTheirOwnRecipientsAndPersonalAggregateFeeds() {
        mockSuccessfulWebsocketDelivery();
        CourseNotificationDTO courseA = createTestNotification(42L);
        CourseNotificationDTO courseB = createTestNotification(43L);
        var shared = createTestUser(3L, "shared");

        ReflectionTestUtils.invokeMethod(courseNotificationWebappService, "sendCourseNotification", courseA, List.of(createTestUser(1L, "a-only"), shared));
        ReflectionTestUtils.invokeMethod(courseNotificationWebappService, "sendCourseNotification", courseB, List.of(createTestUser(2L, "b-only"), shared));

        verify(websocketMessagingService).sendMessageToUser(eq("a-only"), userTopic("/topic/notification/42"), eq(courseA));
        verify(websocketMessagingService).sendMessageToUser(eq("a-only"), userTopic("/topic/notification/all"), eq(courseA));
        verify(websocketMessagingService).sendMessageToUser(eq("shared"), userTopic("/topic/notification/42"), eq(courseA));
        verify(websocketMessagingService).sendMessageToUser(eq("shared"), userTopic("/topic/notification/all"), eq(courseA));
        verify(websocketMessagingService).sendMessageToUser(eq("b-only"), userTopic("/topic/notification/43"), eq(courseB));
        verify(websocketMessagingService).sendMessageToUser(eq("b-only"), userTopic("/topic/notification/all"), eq(courseB));
        verify(websocketMessagingService).sendMessageToUser(eq("shared"), userTopic("/topic/notification/43"), eq(courseB));
        verify(websocketMessagingService).sendMessageToUser(eq("shared"), userTopic("/topic/notification/all"), eq(courseB));
        verifyNoMoreInteractions(websocketMessagingService);
    }

    private void mockSuccessfulWebsocketDelivery() {
        when(websocketMessagingService.sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any())).thenReturn(CompletableFuture.completedFuture(null));
    }

    private CourseNotificationRecipientDTO createTestUser(Long id, String login) {
        return new CourseNotificationRecipientDTO(id, login, null, null, null, null, false);
    }

    private CourseNotificationDTO createTestNotification(Long courseId) {
        return new CourseNotificationDTO("Test Notification", 1L, courseId, ZonedDateTime.now(), CourseNotificationCategory.GENERAL, "Test Course", null,
                new ExerciseOpenForPracticePayloadDTO(1L, "Test Exercise"), "/");
    }
}
