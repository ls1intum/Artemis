package de.tum.cit.aet.artemis.notification.domain.course_notifications;

import java.time.ZonedDateTime;
import java.util.Map;

import de.tum.cit.aet.artemis.notification.annotations.CourseNotificationType;
import de.tum.cit.aet.artemis.notification.dto.payload.TutorialGroupSessionCancelledPayloadDTO;
import de.tum.cit.aet.artemis.notification.util.CourseNotificationPayloads;

/**
 * Notification that tells the students of a tutorial group that one of its sessions was cancelled.
 */
@CourseNotificationType(29)
public class TutorialGroupSessionCancelledNotification extends CourseNotification {

    private final TutorialGroupSessionCancelledPayloadDTO payload;

    /**
     * Default constructor used when creating the notification.
     */
    public TutorialGroupSessionCancelledNotification(Long courseId, String courseTitle, String courseImageUrl, String groupTitle, Long groupId, String sessionDate,
            String notificationText) {
        super(null, courseId, courseTitle, courseImageUrl, ZonedDateTime.now());
        this.payload = new TutorialGroupSessionCancelledPayloadDTO(groupTitle, groupId, sessionDate, notificationText);
    }

    /**
     * Constructor used when loading the existing notification from the database.
     */
    public TutorialGroupSessionCancelledNotification(Long notificationId, Long courseId, ZonedDateTime creationDate, Map<String, String> parameters) {
        super(notificationId, courseId, creationDate, parameters);
        this.payload = CourseNotificationPayloads.parse(parameters, TutorialGroupSessionCancelledPayloadDTO.class);
    }

    @Override
    protected CourseNotificationDeliveryPolicy getDeliveryPolicy() {
        return CourseNotificationDeliveryPolicy.GENERAL;
    }

    @Override
    public String getRelativeWebAppUrl() {
        return "/courses/" + courseId + "/tutorial-groups/" + payload.groupId();
    }

    @Override
    public TutorialGroupSessionCancelledPayloadDTO payload() {
        return payload;
    }
}
